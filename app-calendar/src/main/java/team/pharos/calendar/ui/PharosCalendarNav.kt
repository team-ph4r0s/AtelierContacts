package team.pharos.calendar.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val SettingsChevronSize = 20.dp
private val ExternalIconSize = 18.dp
private val ThemeSegmentMinHeight = 40.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosCalendarApp(
    viewModel: CalendarViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showYearHeatmap by rememberSaveable { mutableStateOf(false) }
    var showDatePickerSheet by rememberSaveable { mutableStateOf(false) }
    var showQuickEntrySheet by rememberSaveable { mutableStateOf(false) }
    var showFreeSlotFinderSheet by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var selectedOccurrence by remember { mutableStateOf<ExpandedOccurrence?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var editorInitialDate by remember { mutableStateOf(uiState.selectedDate) }
    var editorInitialStartMinutes by remember { mutableStateOf<Int?>(null) }
    var didRequestPermissions by rememberSaveable { mutableStateOf(false) }

    val openEditor: (CalendarEvent?, LocalDate, Int?) -> Unit = { event, date, startMinutes ->
        editingEvent = event
        editorInitialDate = date
        editorInitialStartMinutes = startMinutes
        showEditor = true
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.READ_CALENDAR)
            add(Manifest.permission.WRITE_CALENDAR)
            add(Manifest.permission.READ_CONTACTS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.updatePermissions(
            hasCalendar = hasRuntimePermission(context, Manifest.permission.READ_CALENDAR),
            hasContacts = hasRuntimePermission(context, Manifest.permission.READ_CONTACTS)
        )
    }

    LaunchedEffect(Unit) {
        val missing = requiredPermissions.filterNot { hasRuntimePermission(context, it) }
        if (!didRequestPermissions && missing.isNotEmpty()) {
            didRequestPermissions = true
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            viewModel.updatePermissions(
                hasCalendar = hasRuntimePermission(context, Manifest.permission.READ_CALENDAR),
                hasContacts = hasRuntimePermission(context, Manifest.permission.READ_CONTACTS)
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.updatePermissions(
                    hasCalendar = hasRuntimePermission(context, Manifest.permission.READ_CALENDAR),
                    hasContacts = hasRuntimePermission(context, Manifest.permission.READ_CONTACTS)
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val message = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    val linkCopiedMessage = stringResource(R.string.snackbar_link_copied)
    val copiedMessage = stringResource(R.string.snackbar_copied)
    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (BuildConfig.FLAVOR == "offline") R.string.edition_offline else R.string.edition_standard
    )

    val agendaLabel = stringResource(R.string.tab_agenda)
    val monthLabel = stringResource(R.string.tab_month)
    val gridLabel = stringResource(R.string.tab_grid)
    val settingsLabel = stringResource(R.string.tab_settings)

    val navItems = remember(agendaLabel, monthLabel, gridLabel, settingsLabel) {
        listOf(
            PharosNavItem(
                id = PharosCalendarTab.AGENDA.name,
                label = agendaLabel,
                icon = Icons.Rounded.ViewAgenda
            ),
            PharosNavItem(
                id = PharosCalendarTab.MONTH.name,
                label = monthLabel,
                icon = Icons.Rounded.CalendarMonth
            ),
            PharosNavItem(
                id = PharosCalendarTab.GRID.name,
                label = gridLabel,
                icon = Icons.Rounded.ViewWeek
            ),
            PharosNavItem(
                id = PharosCalendarTab.SETTINGS.name,
                label = settingsLabel,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val showScheduleChrome = uiState.activeTab != PharosCalendarTab.SETTINGS
    val showHeatmapAction = uiState.activeTab == PharosCalendarTab.MONTH ||
        uiState.activeTab == PharosCalendarTab.AGENDA

    val topBarTitle = when (uiState.activeTab) {
        PharosCalendarTab.AGENDA -> agendaLabel
        PharosCalendarTab.MONTH -> monthLabel
        PharosCalendarTab.GRID -> gridLabel
        PharosCalendarTab.SETTINGS -> settingsLabel
    }

    Box(modifier = Modifier.fillMaxSize()) {
        PharosScaffold(
            topBar = {
                PharosTopBar(
                    title = topBarTitle,
                    showBottomHairline = uiState.activeTab != PharosCalendarTab.MONTH,
                    actions = {
                        if (showScheduleChrome) {
                            IconButton(
                                onClick = {
                                    haptics.tick()
                                    showFreeSlotFinderSheet = true
                                },
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.EventAvailable,
                                    contentDescription = stringResource(R.string.action_find_free_time),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.tick()
                                    viewModel.goToToday()
                                },
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Today,
                                    contentDescription = stringResource(R.string.action_jump_today),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (showHeatmapAction) {
                            IconButton(
                                onClick = {
                                    haptics.tick()
                                    showYearHeatmap = true
                                },
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GridView,
                                    contentDescription = stringResource(R.string.calendar_month_year_heatmap),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (showScheduleChrome) {
                    FloatingActionButton(
                        onClick = {
                            haptics.tick()
                            showQuickEntrySheet = true
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_add_event)
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            navItems = navItems,
            selectedNavId = uiState.activeTab.name,
            onNavSelect = { id ->
                val target = PharosCalendarTab.entries.firstOrNull { it.name == id } ?: return@PharosScaffold
                if (target != uiState.activeTab) {
                    haptics.tick()
                    viewModel.selectTab(target)
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (uiState.activeTab) {
                    PharosCalendarTab.AGENDA -> {
                        AgendaScreen(
                            uiState = uiState,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                            onEventClick = { occurrence -> selectedOccurrence = occurrence },
                            onToggleTask = viewModel::toggleTaskCompleted,
                            onJumpToToday = viewModel::goToToday,
                            onAddEventForDate = { date ->
                                haptics.tick()
                                openEditor(null, date, null)
                            }
                        )
                    }

                    PharosCalendarTab.MONTH -> {
                        MonthViewScreen(
                            uiState = uiState,
                            onSelectDate = viewModel::selectDate,
                            onNavigateMonth = viewModel::navigateMonth,
                            onOpenDatePicker = { showDatePickerSheet = true },
                            onOpenYearHeatmap = { showYearHeatmap = true },
                            onEventClick = { occurrence -> selectedOccurrence = occurrence },
                            onToggleTask = viewModel::toggleTaskCompleted,
                            onAddEventForDate = { date ->
                                haptics.tick()
                                openEditor(null, date, null)
                            }
                        )
                    }

                    PharosCalendarTab.GRID -> {
                        TimeGridScreen(
                            uiState = uiState,
                            onSelectDate = viewModel::selectDate,
                            onEventClick = { occurrence -> selectedOccurrence = occurrence },
                            onCreateEventAt = { date, startMinutes ->
                                haptics.tick()
                                openEditor(null, date, startMinutes)
                            },
                            onRescheduleEvent = viewModel::rescheduleEvent
                        )
                    }

                    PharosCalendarTab.SETTINGS -> {
                        CalendarSettingsContent(
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange,
                            dynamicColor = dynamicColor,
                            onDynamicColorChange = onDynamicColorChange,
                            hapticsEnabled = hapticsEnabled,
                            onHapticsEnabledChange = onHapticsEnabledChange,
                            preferences = uiState.preferences,
                            onPreferencesChange = { next ->
                                haptics.tick()
                                viewModel.updatePreferences(next)
                            },
                            editionLabel = editionLabel,
                            versionName = BuildConfig.VERSION_NAME,
                            onOpenSupport = {
                                if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                                    scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                                }
                            },
                            onOpenAbout = { showAboutSheet = true }
                        )
                    }
                }
            }
        }

        if (showYearHeatmap) {
            BackHandler { showYearHeatmap = false }
            YearHeatmapScreen(
                year = uiState.displayedYear,
                occurrencesByDate = uiState.occurrencesByDate,
                startOnMonday = uiState.preferences.startOnMonday,
                onNavigateYear = { targetYear ->
                    val delta = targetYear - uiState.displayedYear
                    if (delta != 0) {
                        haptics.tick()
                        viewModel.navigateYear(delta)
                    }
                },
                onSelectMonth = { yearMonth ->
                    haptics.tick()
                    viewModel.selectDate(yearMonth.atDay(1))
                    viewModel.selectTab(PharosCalendarTab.MONTH)
                    showYearHeatmap = false
                },
                onBack = { showYearHeatmap = false }
            )
        }

        if (showEditor) {
            EventEditorScreen(
                initialEvent = editingEvent,
                initialDate = editorInitialDate,
                initialStartMinutes = editorInitialStartMinutes,
                calendars = uiState.calendars,
                defaultReminderMinutes = uiState.preferences.defaultReminderMinutes,
                onSave = { event ->
                    haptics.tick()
                    viewModel.saveEvent(event)
                    showEditor = false
                    editingEvent = null
                },
                onDelete = { event ->
                    haptics.tick()
                    viewModel.deleteEvent(event)
                    showEditor = false
                    editingEvent = null
                },
                onDismiss = {
                    showEditor = false
                    editingEvent = null
                }
            )
        }
    }

    if (showDatePickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showDatePickerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarDatePickerSheetContent(
                initialDate = uiState.selectedDate,
                onSelectDate = { chosen ->
                    haptics.tick()
                    viewModel.selectDate(chosen)
                    showDatePickerSheet = false
                },
                onDismiss = { showDatePickerSheet = false }
            )
        }
    }

    val currentOccurrence = selectedOccurrence
    if (currentOccurrence != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedOccurrence = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            EventDetailSheetContent(
                occurrence = currentOccurrence,
                calendarName = uiState.calendars.firstOrNull {
                    it.id == currentOccurrence.event.calendarId
                }?.name,
                onToggleTask = { event ->
                    haptics.tick()
                    viewModel.toggleTaskCompleted(event)
                    selectedOccurrence = null
                },
                onEdit = { event ->
                    haptics.tick()
                    selectedOccurrence = null
                    openEditor(event, currentOccurrence.displayDate, null)
                },
                onDuplicate = { event ->
                    haptics.tick()
                    selectedOccurrence = null
                    viewModel.duplicateEvent(event)
                },
                onDelete = { event ->
                    haptics.tick()
                    selectedOccurrence = null
                    viewModel.deleteEvent(event)
                },
                onDismiss = { selectedOccurrence = null },
                onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
            )
        }
    }

    if (showQuickEntrySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuickEntrySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QuickEntrySheetContent(
                anchorDate = uiState.selectedDate,
                templates = uiState.templates,
                calendars = uiState.calendars,
                defaultReminderMinutes = uiState.preferences.defaultReminderMinutes,
                onSaveEvent = { event ->
                    haptics.tick()
                    viewModel.saveEvent(event)
                    showQuickEntrySheet = false
                },
                onOpenFullEditor = { prefill ->
                    haptics.tick()
                    showQuickEntrySheet = false
                    openEditor(prefill.copy(id = ""), uiState.selectedDate, null)
                },
                onSaveTemplate = viewModel::saveTemplate,
                onDeleteTemplate = viewModel::deleteTemplate,
                onDismiss = { showQuickEntrySheet = false }
            )
        }
    }

    if (showFreeSlotFinderSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFreeSlotFinderSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            FreeSlotFinderSheetContent(
                occurrences = uiState.expandedOccurrences,
                anchorDate = uiState.selectedDate,
                onSelectSlot = { slot ->
                    haptics.tick()
                    showFreeSlotFinderSheet = false
                    val startZdt = Instant.ofEpochMilli(slot.startEpochMillis)
                        .atZone(ZoneId.systemDefault())
                    openEditor(
                        null,
                        startZdt.toLocalDate(),
                        startZdt.hour * 60 + startZdt.minute
                    )
                },
                onDismiss = { showFreeSlotFinderSheet = false }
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
                        scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                    }
                },
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                }
            )
        }
    }
}

@Composable
private fun CalendarSettingsContent(
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    preferences: CalendarPreferences,
    onPreferencesChange: (CalendarPreferences) -> Unit,
    editionLabel: String,
    versionName: String,
    onOpenSupport: () -> Unit,
    onOpenAbout: () -> Unit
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
                SettingsSwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    checked = dynamicColor,
                    onCheckedChange = onDynamicColorChange
                )
            }

            PharosInsetDivider(startIndent = PharosSpacing.md)
            SettingsSwitchRow(
                title = stringResource(R.string.settings_haptics),
                checked = hapticsEnabled,
                onCheckedChange = onHapticsEnabledChange
            )
        }

        PharosGroupedSection(title = stringResource(R.string.settings_calendar_section)) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_start_monday),
                checked = preferences.startOnMonday,
                onCheckedChange = { checked ->
                    onPreferencesChange(preferences.copy(startOnMonday = checked))
                }
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SettingsSwitchRow(
                title = stringResource(R.string.settings_show_week_numbers),
                checked = preferences.showWeekNumbers,
                onCheckedChange = { checked ->
                    onPreferencesChange(preferences.copy(showWeekNumbers = checked))
                }
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SettingsSwitchRow(
                title = stringResource(R.string.settings_show_birthdays),
                checked = preferences.showBirthdays,
                onCheckedChange = { checked ->
                    onPreferencesChange(preferences.copy(showBirthdays = checked))
                }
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
                meta = versionName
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
                        modifier = Modifier.size(ExternalIconSize)
                    )
                },
                onClick = onOpenSupport
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_about_support),
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(SettingsChevronSize)
                    )
                },
                onClick = onOpenAbout
            )
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    PharosListRow(
        title = title,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        },
        onClick = { onCheckedChange(!checked) }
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
                    .heightIn(min = ThemeSegmentMinHeight)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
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

private fun hasRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
