package team.pharos.calendar.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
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
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val EventAccentDotSize = 10.dp
private val DetailIconSize = 18.dp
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
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var selectedOccurrence by remember { mutableStateOf<ExpandedOccurrence?>(null) }
    var didRequestPermissions by rememberSaveable { mutableStateOf(false) }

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

    val editorComingMessage = stringResource(R.string.editor_coming_next_wave)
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
    val showEditorComingSoon: () -> Unit = {
        haptics.tick()
        scope.launch { snackbarHostState.showSnackbar(editorComingMessage) }
    }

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
                        onClick = showEditorComingSoon,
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
                            onAddEventForDate = { showEditorComingSoon() }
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
                            onAddEventForDate = { showEditorComingSoon() }
                        )
                    }

                    PharosCalendarTab.GRID -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            PharosEmptyState(
                                icon = Icons.Rounded.ViewWeek,
                                title = stringResource(R.string.grid_placeholder_title),
                                description = stringResource(R.string.grid_placeholder_desc)
                            )
                        }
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
            EventSummarySheetContent(
                occurrence = currentOccurrence,
                onToggleTask = {
                    haptics.tick()
                    viewModel.toggleTaskCompleted(currentOccurrence.event)
                    selectedOccurrence = currentOccurrence.copy(
                        event = currentOccurrence.event.copy(
                            isCompleted = !currentOccurrence.event.isCompleted
                        )
                    )
                },
                onClose = { selectedOccurrence = null }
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

@Composable
private fun EventSummarySheetContent(
    occurrence: ExpandedOccurrence,
    onToggleTask: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val zone = remember { ZoneId.systemDefault() }
    val event = occurrence.event
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        if ((event.colorArgb ushr 24) == 0) fallbackColor else Color(event.colorArgb)
    }

    val titleText = event.title.trim().ifEmpty { stringResource(R.string.agenda_event_untitled) }
    val allDayLabel = stringResource(R.string.agenda_all_day)
    val whenText = remember(occurrence, locale, use24Hour, zone, allDayLabel) {
        formatSummaryTime(occurrence, zone, locale, use24Hour, allDayLabel)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(EventAccentDotSize)
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .background(accentColor)
            )
            Text(
                text = titleText,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(DetailIconSize)
            )
            Text(
                text = whenText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (event.location.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = stringResource(R.string.event_detail_location),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(DetailIconSize)
                )
                Text(
                    text = event.location.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (event.description.isNotBlank()) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(
                    text = stringResource(R.string.event_detail_notes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = event.description.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (event.isTask) {
                OutlinedButton(
                    onClick = onToggleTask,
                    shape = RoundedCornerShape(PharosCornerRadius.control)
                ) {
                    Icon(
                        imageVector = if (event.isCompleted) {
                            Icons.Rounded.CheckCircle
                        } else {
                            Icons.Rounded.RadioButtonUnchecked
                        },
                        contentDescription = null,
                        modifier = Modifier.size(DetailIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(
                            if (event.isCompleted) R.string.event_detail_task_done else R.string.event_detail_task_open
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Button(
                onClick = onClose,
                shape = RoundedCornerShape(PharosCornerRadius.control)
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xs))
    }
}

private fun formatSummaryTime(
    occurrence: ExpandedOccurrence,
    zone: ZoneId,
    locale: Locale,
    use24Hour: Boolean,
    allDayLabel: String
): String {
    val dateFormatter = DateTimeFormatter.ofPattern("EEE, d MMMM yyyy", locale)
    val dateText = occurrence.displayDate.format(dateFormatter).replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
    if (occurrence.isAllDay) return "$dateText · $allDayLabel"

    val timePattern = if (use24Hour) "HH:mm" else "h:mm a"
    val timeFormatter = DateTimeFormatter.ofPattern(timePattern, locale)
    val start = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(zone).format(timeFormatter)
    return if (occurrence.endEpochMillis > occurrence.startEpochMillis) {
        val end = Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(zone).format(timeFormatter)
        "$dateText · $start – $end"
    } else {
        "$dateText · $start"
    }
}

private fun hasRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
