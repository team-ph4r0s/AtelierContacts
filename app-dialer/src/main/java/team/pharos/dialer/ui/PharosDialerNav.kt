package team.pharos.dialer.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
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
import team.pharos.dialer.BuildConfig
import team.pharos.dialer.R
import team.pharos.dialer.telecom.DefaultDialerHelper

private const val PERMISSION_PREFS_NAME = "pharos_dialer_permissions"
private const val KEY_RUNTIME_PERMISSIONS_REQUESTED = "runtime_permissions_requested"

private val DIALER_RUNTIME_PERMISSIONS = arrayOf(
    Manifest.permission.READ_CONTACTS,
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.CALL_PHONE,
    Manifest.permission.READ_PHONE_STATE
)

private fun tabFromId(id: String): PharosDialerTab =
    PharosDialerTab.entries.firstOrNull { it.name == id } ?: PharosDialerTab.KEYPAD

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosDialerApp(
    viewModel: DialerViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    initialDialNumber: String? = null,
    onInitialDialConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = rememberPharosHaptics(enabled = hapticsEnabled)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val blocklistRules by viewModel.blocklistRules.collectAsStateWithLifecycle()
    val blockHiddenNumbers by viewModel.blockHiddenNumbers.collectAsStateWithLifecycle()
    val isRu = remember { Locale.getDefault().language.equals("ru", ignoreCase = true) }

    var showSpeedDialSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }
    var showBlocklist by rememberSaveable { mutableStateOf(false) }

    val exportBlocklistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBlocklistToUri(uri)
        }
    }

    val importBlocklistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importBlocklistFromUri(uri)
        }
    }

    val permissionPrefs = remember(context) {
        (context.applicationContext ?: context)
            .getSharedPreferences(PERMISSION_PREFS_NAME, Context.MODE_PRIVATE)
    }

    val refreshPermissions = remember(context, viewModel) {
        {
            viewModel.updatePermissions(
                hasContacts = context.hasPermission(Manifest.permission.READ_CONTACTS),
                hasCallLog = context.hasPermission(Manifest.permission.READ_CALL_LOG)
            )
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
        refreshPermissions()
    }

    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        refreshPermissions()
        viewModel.refreshAll()
    }

    val requestDefaultDialer = remember(context, defaultDialerLauncher) {
        {
            val intent = DefaultDialerHelper.createDefaultDialerIntent(context)
            if (intent != null) {
                runCatching { defaultDialerLauncher.launch(intent) }
            }
        }
    }

    val requestRuntimePermissions = remember(permissionPrefs, permissionLauncher) {
        {
            permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
            permissionLauncher.launch(DIALER_RUNTIME_PERMISSIONS)
        }
    }

    LaunchedEffect(Unit) {
        refreshPermissions()
        val alreadyRequested = permissionPrefs.getBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, false)
        val hasMissingPermission = DIALER_RUNTIME_PERMISSIONS.any { !context.hasPermission(it) }
        if (!alreadyRequested && hasMissingPermission) {
            permissionPrefs.edit { putBoolean(KEY_RUNTIME_PERMISSIONS_REQUESTED, true) }
            permissionLauncher.launch(DIALER_RUNTIME_PERMISSIONS)
        }
    }

    DisposableEffect(lifecycleOwner) {
        var wasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> wasPaused = true
                Lifecycle.Event.ON_RESUME -> {
                    refreshPermissions()
                    if (wasPaused) {
                        wasPaused = false
                        viewModel.refreshAll()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(initialDialNumber) {
        val number = initialDialNumber?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        viewModel.setDialInput(number)
        viewModel.selectTab(PharosDialerTab.KEYPAD)
        onInitialDialConsumed()
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    val navItems = listOf(
        PharosNavItem(
            id = PharosDialerTab.KEYPAD.name,
            label = stringResource(R.string.tab_keypad),
            icon = Icons.Rounded.Dialpad
        ),
        PharosNavItem(
            id = PharosDialerTab.RECENTS.name,
            label = stringResource(R.string.tab_recents),
            icon = Icons.Rounded.History,
            badgeCount = uiState.missedCount
        ),
        PharosNavItem(
            id = PharosDialerTab.RECORDINGS.name,
            label = stringResource(R.string.tab_recordings),
            icon = Icons.Rounded.Mic,
            badgeCount = uiState.recordingsCount
        ),
        PharosNavItem(
            id = PharosDialerTab.SETTINGS.name,
            label = stringResource(R.string.tab_settings),
            icon = Icons.Rounded.Settings
        )
    )

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (BuildConfig.FLAVOR == "offline") R.string.edition_offline else R.string.edition_standard
    )
    val linkCopiedMessage = if (isRu) "Ссылка скопирована" else "Link copied"
    val copiedMessage = if (isRu) "Скопировано" else "Copied"

    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
        }
    }

    val copyTextWithFeedback: (String, String) -> Unit = { label, text ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
    }

    if (showBlocklist) {
        BackHandler { showBlocklist = false }
        Box(modifier = Modifier.fillMaxSize()) {
            BlocklistScreen(
                rules = blocklistRules,
                blockHiddenNumbers = blockHiddenNumbers,
                onBack = { showBlocklist = false },
                onToggleBlockHidden = { enabled ->
                    viewModel.setBlockHiddenNumbers(enabled)
                },
                onAddRule = { pattern, matchType, label, isAllowlist ->
                    viewModel.addBlocklistRule(pattern, matchType, label, isAllowlist)
                },
                onDeleteRule = { id ->
                    viewModel.deleteBlocklistRule(id)
                },
                onExportRules = {
                    exportBlocklistLauncher.launch("pharos-blocklist.json")
                },
                onImportRules = {
                    importBlocklistLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    } else {
        PharosScaffold(
            topBar = {
                DialerTopBar(
                    activeTab = uiState.activeTab,
                    appName = appName,
                    isDefaultDialer = uiState.isDefaultDialer,
                    onSetDefaultDialer = {
                        haptics.tick()
                        requestDefaultDialer()
                    }
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            navItems = navItems,
            selectedNavId = uiState.activeTab.name,
            onNavSelect = { nextId ->
                val nextTab = tabFromId(nextId)
                if (nextTab != uiState.activeTab) {
                    haptics.tick()
                    viewModel.selectTab(nextTab)
                    if (nextTab == PharosDialerTab.RECENTS && uiState.missedCount > 0) {
                        viewModel.markMissedRead()
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (uiState.activeTab) {
                    PharosDialerTab.KEYPAD -> {
                        KeypadScreen(
                            uiState = uiState,
                            onAppendDigit = { digit ->
                                haptics.dialKey()
                                viewModel.appendDigit(digit)
                            },
                            onBackspace = {
                                haptics.tick()
                                viewModel.backspaceDigit()
                            },
                            onClearInput = {
                                haptics.tick()
                                viewModel.clearDialInput()
                            },
                            onLongPressSpeedDial = { slot ->
                                haptics.confirm()
                                viewModel.triggerSpeedDial(slot)
                            },
                            onCallClick = { number ->
                                haptics.confirm()
                                viewModel.placeCall(number)
                            },
                            onSelectSimIndex = { index ->
                                haptics.tick()
                                viewModel.selectSimIndex(index)
                            },
                            onSmsClick = { number -> openSms(context, number) },
                            onAddContactClick = { number -> openAddContact(context, number) },
                            onOpenSpeedDial = {
                                haptics.tick()
                                showSpeedDialSheet = true
                            }
                        )
                    }

                    PharosDialerTab.RECENTS -> {
                        RecentsScreen(
                            uiState = uiState,
                            onSelectFilter = { filter ->
                                haptics.tick()
                                viewModel.selectCallLogFilter(filter)
                            },
                            onQueryChange = viewModel::onCallLogQueryChange,
                            onCallClick = { number, simOverride ->
                                haptics.confirm()
                                viewModel.placeCall(number, simOverride)
                            },
                            onSmsClick = { number -> openSms(context, number) },
                            onAddContactClick = { number -> openAddContact(context, number) },
                            onBlockNumberClick = { number, label ->
                                haptics.warning()
                                viewModel.blockNumber(number, label)
                            },
                            onDeleteGroup = { entryIds ->
                                haptics.warning()
                                viewModel.deleteCallLogGroup(entryIds)
                            },
                            onRequestPermissions = requestRuntimePermissions,
                            onOpenRecording = {
                                haptics.tick()
                                viewModel.selectTab(PharosDialerTab.RECORDINGS)
                            }
                        )
                    }

                    PharosDialerTab.RECORDINGS -> {
                        RecordingsPlaceholderScreen()
                    }

                    PharosDialerTab.SETTINGS -> {
                        DialerSettingsPlaceholderScreen(
                            editionLabel = editionLabel,
                            isDefaultDialer = uiState.isDefaultDialer,
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            onRequestDefaultDialer = {
                                haptics.tick()
                                requestDefaultDialer()
                            },
                            onOpenSpeedDial = {
                                haptics.tick()
                                showSpeedDialSheet = true
                            },
                            onOpenBlocklist = {
                                haptics.tick()
                                showBlocklist = true
                            },
                            onOpenAbout = { showAboutSheet = true },
                            onOpenSupportUrl = { openLinkWithFallback(SupportLinks.DONATION_URL) }
                        )
                    }
                }
            }
        }
    }

    if (showSpeedDialSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSpeedDialSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SpeedDialSheetContent(
                speedDials = uiState.speedDials,
                contacts = uiState.contacts,
                onSaveSlot = { slot, phoneNumber, displayName ->
                    haptics.confirm()
                    viewModel.saveSpeedDial(slot, phoneNumber, displayName)
                },
                onClearSlot = { slot ->
                    haptics.tick()
                    viewModel.clearSpeedDial(slot)
                },
                onCallSlot = { phoneNumber ->
                    haptics.confirm()
                    showSpeedDialSheet = false
                    viewModel.placeCall(phoneNumber)
                },
                onDismiss = { showSpeedDialSheet = false }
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
                onOpenUrl = openLinkWithFallback,
                onCopyText = copyTextWithFeedback
            )
        }
    }
}

@Composable
private fun DialerTopBar(
    activeTab: PharosDialerTab,
    appName: String,
    isDefaultDialer: Boolean,
    onSetDefaultDialer: () -> Unit
) {
    val title = when (activeTab) {
        PharosDialerTab.KEYPAD -> appName
        PharosDialerTab.RECENTS -> stringResource(R.string.tab_recents)
        PharosDialerTab.RECORDINGS -> stringResource(R.string.tab_recordings)
        PharosDialerTab.SETTINGS -> stringResource(R.string.tab_settings)
    }

    PharosTopBar(
        title = title,
        actions = {
            if (activeTab == PharosDialerTab.KEYPAD && !isDefaultDialer) {
                SetDefaultDialerChip(onClick = onSetDefaultDialer)
            }
        }
    )
}

@Composable
private fun SetDefaultDialerChip(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = PharosSpacing.minTouchTarget)
            .padding(end = PharosSpacing.xs)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = PharosTheme.colors.accentSoft,
            contentColor = PharosTheme.colors.accentInk,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Text(
                text = stringResource(R.string.dialer_set_default),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 7.dp)
            )
        }
    }
}

@Composable
private fun RecordingsPlaceholderScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        PharosEmptyState(
            icon = Icons.Rounded.Mic,
            title = stringResource(R.string.recordings_placeholder_title),
            description = stringResource(R.string.recordings_placeholder_desc)
        )
    }
}

@Composable
private fun DialerSettingsPlaceholderScreen(
    editionLabel: String,
    isDefaultDialer: Boolean,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onRequestDefaultDialer: () -> Unit,
    onOpenSpeedDial: () -> Unit,
    onOpenBlocklist: () -> Unit,
    onOpenAbout: () -> Unit,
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
                ThemeModeSelectorRow(selected = themeMode, onSelect = onThemeModeChange)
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

        PharosGroupedSection(title = stringResource(R.string.settings_dialer_section)) {
            PharosListRow(
                title = stringResource(R.string.settings_default_dialer),
                meta = stringResource(
                    if (isDefaultDialer) R.string.dialer_is_default else R.string.dialer_set_default
                ),
                trailing = if (!isDefaultDialer) {
                    { ChevronTrailingIcon() }
                } else {
                    null
                },
                onClick = if (!isDefaultDialer) onRequestDefaultDialer else null
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.keypad_speed_dial),
                trailing = { ChevronTrailingIcon() },
                onClick = onOpenSpeedDial
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.blocklist_title),
                subtitle = stringResource(R.string.settings_blocklist_desc),
                trailing = { ChevronTrailingIcon() },
                onClick = onOpenBlocklist
            )
        }

        PharosGroupedSection(title = stringResource(R.string.settings_about_section)) {
            PharosListRow(
                title = stringResource(R.string.settings_edition_row),
                meta = editionLabel
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_version_row),
                meta = BuildConfig.VERSION_NAME
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_about_support),
                trailing = { ChevronTrailingIcon() },
                onClick = onOpenAbout
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_support_link),
                subtitle = SupportLinks.DONATION_URL,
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
private fun ChevronTrailingIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp)
    )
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
                    .padding(horizontal = 4.dp, vertical = 6.dp),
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

fun openSms(context: Context, number: String): Boolean {
    val sanitized = sanitizeActionNumber(number) ?: return false
    val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", sanitized, null)).apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

fun openAddContact(context: Context, number: String): Boolean {
    val sanitized = sanitizeActionNumber(number) ?: return false
    val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
        type = ContactsContract.RawContacts.CONTENT_TYPE
        putExtra(ContactsContract.Intents.Insert.PHONE, sanitized)
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

private fun sanitizeActionNumber(rawNumber: String): String? {
    val cleaned = buildString(rawNumber.length) {
        for (ch in rawNumber) {
            if (ch >= ' ' && ch != '\u007F') append(ch)
        }
    }.trim()
    return cleaned.takeIf { it.isNotEmpty() }
}

private fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
