package team.pharos.contacts.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import team.pharos.common.ContactRecord
import team.pharos.common.SupportLinks
import team.pharos.contacts.BuildConfig
import team.pharos.contacts.R
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val PERMISSION_PREFS_NAME = "pharos_contacts_permissions"
private const val KEY_CONTACTS_PERMISSION_REQUESTED = "contacts_permission_requested"

private val CONTACTS_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.WRITE_CONTACTS
)

private fun tabFromId(id: String): PharosContactsTab =
    PharosContactsTab.entries.firstOrNull { it.name == id } ?: PharosContactsTab.CONTACTS

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosContactsApp(
    viewModel: ContactsViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val permissionPrefs = remember(context) {
        (context.applicationContext ?: context)
            .getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }
    var hasRequestedPermission by rememberSaveable {
        mutableStateOf(permissionPrefs.getBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, false))
    }

    val selectedTab = uiState.activeTab
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var quickViewContact by remember { mutableStateOf<ContactRecord?>(null) }

    val latestHasRequested by rememberUpdatedState(hasRequestedPermission)
    val refreshPermissionStatus = remember(context, viewModel) {
        { requested: Boolean ->
            val status = resolveContactsPermissionStatus(context, requested)
            viewModel.onPermissionStatusChanged(status)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        hasRequestedPermission = true
        permissionPrefs.edit { putBoolean(KEY_CONTACTS_PERMISSION_REQUESTED, true) }
        refreshPermissionStatus(true)
    }

    LaunchedEffect(Unit) {
        refreshPermissionStatus(latestHasRequested)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshPermissionStatus(latestHasRequested)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val undoLabel = stringResource(R.string.action_undo)
    val editorComingSoonMsg = stringResource(R.string.editor_coming_next_wave)
    val phoneCopiedMsg = stringResource(R.string.phone_copied)
    val unnamedLabel = stringResource(R.string.contacts_unnamed)

    LaunchedEffect(uiState.pendingSnackbarMessage, uiState.canUndo) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = if (uiState.canUndo) undoLabel else null,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && uiState.canUndo) {
            viewModel.undoLastAction()
        }
        viewModel.clearSnackbar()
    }

    val navItems = listOf(
        PharosNavItem(
            id = PharosContactsTab.CONTACTS.name,
            label = stringResource(R.string.tab_contacts),
            icon = Icons.Rounded.Contacts
        ),
        PharosNavItem(
            id = PharosContactsTab.HYGIENE.name,
            label = stringResource(R.string.tab_hygiene),
            icon = Icons.Rounded.CleaningServices,
            badgeCount = uiState.needsAttentionCount + uiState.duplicateClusterCount
        ),
        PharosNavItem(
            id = PharosContactsTab.BIRTHDAYS.name,
            label = stringResource(R.string.tab_birthdays),
            icon = Icons.Rounded.Cake,
            badgeCount = uiState.birthdayCount
        ),
        PharosNavItem(
            id = PharosContactsTab.SETTINGS.name,
            label = stringResource(R.string.tab_settings),
            icon = Icons.Rounded.Settings
        )
    )

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (BuildConfig.FLAVOR == "offline") R.string.edition_offline else R.string.edition_standard
    )
    val isPermissionGranted = uiState.permissionStatus == ContactsPermissionStatus.GRANTED
    val showContactsSubtitle = isPermissionGranted && !uiState.isLoading

    PharosScaffold(
        topBar = {
            PharosContactsTopBar(
                selectedTab = selectedTab,
                appName = appName,
                uiState = uiState,
                showContactsSubtitle = showContactsSubtitle,
                onClearSelection = { viewModel.clearSelection() },
                onSelectAll = { viewModel.selectAllVisible() },
                onFavoriteSelected = {
                    val allFavorite = uiState.allContacts
                        .filter { it.id in uiState.selectedIds }
                        .let { list -> list.isNotEmpty() && list.all { it.favorite } }
                    haptics.confirm()
                    viewModel.setSelectedFavorite(!allFavorite)
                },
                onRequestDeleteSelected = { showDeleteDialog = true },
                onToggleSortByLastName = {
                    haptics.tick()
                    viewModel.toggleSortByLastName()
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == PharosContactsTab.CONTACTS && isPermissionGranted && !uiState.isMultiSelectActive) {
                FloatingActionButton(
                    onClick = {
                        haptics.tick()
                        scope.launch { snackbarHostState.showSnackbar(editorComingSoonMsg) }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PersonAdd,
                        contentDescription = stringResource(R.string.action_add_contact)
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        navItems = navItems,
        selectedNavId = selectedTab.name,
        onNavSelect = { nextId ->
            val nextTab = tabFromId(nextId)
            if (nextTab != selectedTab) {
                haptics.tick()
                viewModel.selectTab(nextTab)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                PharosContactsTab.CONTACTS -> {
                    if (!isPermissionGranted) {
                        ContactsPermissionScreen(
                            status = uiState.permissionStatus,
                            onRequestPermission = { permissionLauncher.launch(CONTACTS_PERMISSIONS) },
                            onOpenAppSettings = { openAppSettings(context) }
                        )
                    } else {
                        ContactsListScreen(
                            uiState = uiState,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onSelectFilter = viewModel::selectFilter,
                            onContactClick = { contact ->
                                if (uiState.isMultiSelectActive) {
                                    viewModel.toggleSelection(contact.id)
                                } else {
                                    quickViewContact = contact
                                }
                            },
                            onToggleSelection = { contactId ->
                                haptics.confirm()
                                viewModel.toggleSelection(contactId)
                            },
                            onCallClick = { phone -> dialNumber(context, phone) },
                            onSmsClick = { phone -> sendSms(context, phone) },
                            onToggleFavorite = { contact ->
                                haptics.tick()
                                viewModel.toggleFavorite(contact)
                            },
                            onRefresh = { viewModel.refreshContacts() }
                        )
                    }
                }

                PharosContactsTab.HYGIENE -> {
                    HygieneSummaryTab(
                        needsAttentionCount = uiState.needsAttentionCount,
                        duplicateClusterCount = uiState.duplicateClusterCount
                    )
                }

                PharosContactsTab.BIRTHDAYS -> {
                    BirthdaysSummaryTab(
                        contacts = uiState.allContacts,
                        unnamedLabel = unnamedLabel,
                        onContactClick = { contact -> quickViewContact = contact }
                    )
                }

                PharosContactsTab.SETTINGS -> {
                    SettingsTab(
                        editionLabel = editionLabel,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        dynamicColor = dynamicColor,
                        onDynamicColorChange = onDynamicColorChange,
                        hapticsEnabled = hapticsEnabled,
                        onHapticsEnabledChange = onHapticsEnabledChange,
                        onOpenAboutSheet = { showAboutSheet = true },
                        onOpenSupportUrl = {
                            if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                                copyToClipboard(context, SupportLinks.DONATION_URL, SupportLinks.DONATION_URL)
                                scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                            }
                        }
                    )
                }
            }
        }
    }

    if (showDeleteDialog) {
        val selectedCount = uiState.selectedIds.size
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(text = stringResource(R.string.delete_selected_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(
                        text = pluralStringResource(
                            R.plurals.delete_selected_count,
                            selectedCount,
                            selectedCount
                        )
                    )
                    Text(
                        text = stringResource(R.string.delete_selected_message),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        haptics.warning()
                        viewModel.deleteSelectedToTrash()
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            }
        )
    }

    val activeContact = quickViewContact?.let { current ->
        uiState.allContacts.firstOrNull { it.id == current.id } ?: current
    }
    if (activeContact != null) {
        ModalBottomSheet(
            onDismissRequest = { quickViewContact = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ContactQuickSummarySheet(
                contact = activeContact,
                unnamedLabel = unnamedLabel,
                onCall = { phone -> dialNumber(context, phone) },
                onMessage = { phone -> sendSms(context, phone) },
                onCopyPhone = { phone ->
                    copyToClipboard(context, activeContact.displayName.ifBlank { unnamedLabel }, phone)
                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                },
                onToggleFavorite = {
                    haptics.tick()
                    viewModel.toggleFavorite(activeContact)
                }
            )
        }
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PharosAboutSupportContent(
                appName = appName,
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        copyToClipboard(context, url, url)
                        scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                    }
                },
                onCopyText = { label, text ->
                    copyToClipboard(context, label, text)
                    scope.launch { snackbarHostState.showSnackbar(phoneCopiedMsg) }
                }
            )
        }
    }
}

@Composable
private fun PharosContactsTopBar(
    selectedTab: PharosContactsTab,
    appName: String,
    uiState: ContactsUiState,
    showContactsSubtitle: Boolean,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onFavoriteSelected: () -> Unit,
    onRequestDeleteSelected: () -> Unit,
    onToggleSortByLastName: () -> Unit
) {
    when {
        selectedTab == PharosContactsTab.CONTACTS && uiState.isMultiSelectActive -> {
            val selectedCount = uiState.selectedIds.size
            PharosTopBar(
                title = pluralStringResource(
                    R.plurals.selected_contacts_count,
                    selectedCount,
                    selectedCount
                ),
                containerColor = PharosTheme.colors.accentSoft,
                showBottomHairline = true,
                actions = {
                    IconButton(onClick = onClearSelection) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close)
                        )
                    }
                    IconButton(onClick = onSelectAll) {
                        Icon(
                            imageVector = Icons.Rounded.SelectAll,
                            contentDescription = stringResource(R.string.action_select_all)
                        )
                    }
                    IconButton(onClick = onFavoriteSelected) {
                        Icon(
                            imageVector = Icons.Rounded.StarOutline,
                            contentDescription = stringResource(R.string.action_favorite)
                        )
                    }
                    IconButton(onClick = onRequestDeleteSelected) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_delete),
                            tint = PharosTheme.colors.danger
                        )
                    }
                }
            )
        }

        selectedTab == PharosContactsTab.CONTACTS -> {
            val subtitle = if (showContactsSubtitle) {
                pluralStringResource(
                    R.plurals.contacts_count_subtitle,
                    uiState.visibleCount,
                    uiState.visibleCount
                )
            } else {
                null
            }
            val sortDescriptionRes = if (uiState.sortByLastName) {
                R.string.action_sort_first_name
            } else {
                R.string.action_sort_last_name
            }
            PharosTopBar(
                title = appName,
                subtitle = subtitle,
                actions = {
                    if (showContactsSubtitle && uiState.allContacts.isNotEmpty()) {
                        IconButton(onClick = onToggleSortByLastName) {
                            Icon(
                                imageVector = Icons.Rounded.SortByAlpha,
                                contentDescription = stringResource(sortDescriptionRes)
                            )
                        }
                    }
                }
            )
        }

        selectedTab == PharosContactsTab.HYGIENE -> {
            PharosTopBar(title = stringResource(R.string.tab_hygiene))
        }

        selectedTab == PharosContactsTab.BIRTHDAYS -> {
            PharosTopBar(title = stringResource(R.string.tab_birthdays))
        }

        selectedTab == PharosContactsTab.SETTINGS -> {
            PharosTopBar(title = stringResource(R.string.tab_settings))
        }
    }
}

@Composable
private fun HygieneSummaryTab(
    needsAttentionCount: Int,
    duplicateClusterCount: Int
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        PharosGroupedSection(
            title = stringResource(R.string.hygiene_section_summary),
            footer = stringResource(R.string.hygiene_preview_note)
        ) {
            PharosListRow(
                title = stringResource(R.string.hygiene_attention_row),
                meta = needsAttentionCount.toString()
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.hygiene_duplicates_row),
                meta = duplicateClusterCount.toString()
            )
        }
    }
}

@Composable
private fun BirthdaysSummaryTab(
    contacts: List<ContactRecord>,
    unnamedLabel: String,
    onContactClick: (ContactRecord) -> Unit
) {
    val withBirthdays = remember(contacts) {
        contacts
            .filter { !it.birthday.isNullOrBlank() }
            .sortedWith(compareBy({ it.birthday.orEmpty() }, { it.displayName.lowercase() }))
    }

    if (withBirthdays.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            PharosEmptyState(
                icon = Icons.Rounded.Cake,
                title = stringResource(R.string.birthdays_empty_title),
                description = stringResource(R.string.birthdays_empty_desc)
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        PharosGroupedSection {
            withBirthdays.forEachIndexed { index, contact ->
                val resolvedName = contact.displayName.ifBlank { unnamedLabel }
                PharosListRow(
                    title = resolvedName,
                    subtitle = contact.organization.takeIf { it.isNotBlank() },
                    meta = contact.birthday,
                    leading = {
                        PharosAvatar(
                            name = resolvedName,
                            isStarred = contact.favorite
                        )
                    },
                    onClick = { onContactClick(contact) }
                )
                if (index < withBirthdays.lastIndex) {
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    editionLabel: String,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenAboutSheet: () -> Unit,
    onOpenSupportUrl: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        PharosGroupedSection(title = stringResource(R.string.settings_appearance)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = stringResource(R.string.settings_theme_mode),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                ThemeModeSelectorRow(
                    selected = themeMode,
                    onSelect = onThemeModeChange
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    trailing = {
                        Switch(
                            checked = dynamicColor,
                            onCheckedChange = onDynamicColorChange
                        )
                    },
                    onClick = { onDynamicColorChange(!dynamicColor) }
                )
            }

            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_haptics),
                trailing = {
                    Switch(
                        checked = hapticsEnabled,
                        onCheckedChange = onHapticsEnabledChange
                    )
                },
                onClick = { onHapticsEnabledChange(!hapticsEnabled) }
            )
        }

        PharosGroupedSection(title = stringResource(R.string.settings_about_section)) {
            PharosListRow(
                title = editionLabel,
                meta = BuildConfig.VERSION_NAME
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_version_row),
                meta = BuildConfig.VERSION_NAME
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_about_support),
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                },
                onClick = onOpenAboutSheet
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_support_link),
                subtitle = stringResource(R.string.settings_support_desc),
                trailing = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = onOpenSupportUrl
            )
        }
    }
}

@Composable
private fun ThemeModeSelectorRow(
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val options = listOf(
        PharosThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
        PharosThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
        PharosThemeMode.DARK to stringResource(R.string.settings_theme_dark),
        PharosThemeMode.AMOLED to stringResource(R.string.settings_theme_amoled)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (mode, label) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) {
                            PharosTheme.colors.accentSoft
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                        }
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) }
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
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ContactQuickSummarySheet(
    contact: ContactRecord,
    unnamedLabel: String,
    onCall: (String) -> Unit,
    onMessage: (String) -> Unit,
    onCopyPhone: (String) -> Unit,
    onToggleFavorite: () -> Unit
) {
    val resolvedName = contact.displayName.ifBlank { unnamedLabel }
    val primaryPhone = remember(contact) {
        contact.effectivePhones().firstOrNull { it.number.isNotBlank() }?.number
    }
    val primaryEmail = remember(contact) {
        contact.effectiveEmails().firstOrNull { it.address.isNotBlank() }?.address
    }
    val subtitleParts = listOfNotNull(
        contact.title.takeIf { it.isNotBlank() },
        contact.organization.takeIf { it.isNotBlank() }
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PharosAvatar(
                name = resolvedName,
                size = 52.dp,
                isStarred = contact.favorite
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = resolvedName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleParts.isNotEmpty()) {
                    Text(
                        text = subtitleParts.joinToString(separator = " · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (contact.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = stringResource(R.string.action_favorite),
                    tint = if (contact.favorite) {
                        PharosTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        if (primaryPhone != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                FilledTonalButton(
                    onClick = { onCall(primaryPhone) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_call),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = { onMessage(primaryPhone) },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Message,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_message),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val hasDetails = primaryPhone != null || primaryEmail != null || !contact.birthday.isNullOrBlank()
        if (hasDetails) {
            PharosGroupedSection {
                var needsDivider = false
                if (primaryPhone != null) {
                    PharosListRow(
                        title = primaryPhone,
                        trailing = {
                            IconButton(onClick = { onCopyPhone(primaryPhone) }) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy_phone),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        },
                        onClick = { onCopyPhone(primaryPhone) }
                    )
                    needsDivider = true
                }
                if (primaryEmail != null) {
                    if (needsDivider) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                    PharosListRow(title = primaryEmail)
                    needsDivider = true
                }
                val birthday = contact.birthday?.takeIf { it.isNotBlank() }
                if (birthday != null) {
                    if (needsDivider) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                    PharosListRow(
                        title = birthday,
                        leading = {
                            Icon(
                                imageVector = Icons.Rounded.Cake,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.sm))
    }
}

private fun resolveContactsPermissionStatus(
    context: Context,
    hasRequestedBefore: Boolean
): ContactsPermissionStatus {
    val readGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
    if (readGranted) return ContactsPermissionStatus.GRANTED
    if (!hasRequestedBefore) return ContactsPermissionStatus.NOT_REQUESTED
    val activity = context.findActivity()
    val shouldShowRationale = activity != null && (
        ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.READ_CONTACTS
        ) || ActivityCompat.shouldShowRequestPermissionRationale(
            activity,
            Manifest.permission.WRITE_CONTACTS
        )
    )
    return if (shouldShowRationale) {
        ContactsPermissionStatus.DENIED_CAN_RETRY
    } else {
        ContactsPermissionStatus.PERMANENTLY_DENIED
    }
}

private fun openAppSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun dialNumber(context: Context, phone: String) {
    val trimmed = phone.trim()
    if (trimmed.isEmpty()) return
    runCatching {
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(trimmed)))
        context.startActivity(intent)
    }
}

private fun sendSms(context: Context, phone: String) {
    val trimmed = phone.trim()
    if (trimmed.isEmpty()) return
    runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(trimmed)))
        context.startActivity(intent)
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
