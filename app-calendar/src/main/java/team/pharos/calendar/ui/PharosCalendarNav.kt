package team.pharos.calendar.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.sync.SyncProviderType
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val DEFAULT_ICS_FILENAME = "pharos-calendar.ics"
private const val DEFAULT_VAULT_FILENAME = "pharos-calendar.phvault"
private const val FLAVOR_OFFLINE = "offline"
private const val PHAROS_CALENDAR_REPO_NAME = "PharosCalendar"
private const val PHAROS_CALENDAR_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosCalendar/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosCalendar/"
private const val DEFAULT_LOCAL_CALENDAR_ID = "local:1"
private const val DEFAULT_LOCAL_CALENDAR_COLOR_ARGB: Int = 0xFF0F766E.toInt()
private const val MIN_DEEP_LINK_YEAR = 1970
private const val MAX_DEEP_LINK_YEAR = 2100
private const val DEFAULT_DEEP_LINK_FALLBACK_HOUR = 9
private const val DEFAULT_DEEP_LINK_DURATION_HOURS = 1L
private val ICS_IMPORT_MIME_TYPES = arrayOf("text/calendar", "application/ics", "*/*")
private val VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")
private val DialogChevronSize = 20.dp

private enum class PassphraseDialogMode {
    EXPORT_VAULT,
    IMPORT_VAULT,
    SYNC
}

@Immutable
private data class EditorOverlayState(
    val sessionKey: Long,
    val initialEvent: CalendarEvent?,
    val initialDate: LocalDate,
    val initialStartMinutes: Int?
)

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language == "ru") ru else en

private fun cloudSignInUnavailableMessage(isOfflineFlavor: Boolean): String = if (isOfflineFlavor) {
    navLocalized(
        ru = "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup."
    )
} else {
    navLocalized(
        ru = "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup."
    )
}

private val LEGACY_VAULT_SAVED_RU = Regex("""Резервная копия сохранена \(объектов: (\d+)\)""")
private val LEGACY_VAULT_SAVED_EN = Regex("""Encrypted backup saved \((\d+) items\)""")
private val LEGACY_VAULT_RESTORED_RU = Regex("""Восстановлено объектов: (\d+)""")
private val LEGACY_VAULT_RESTORED_EN = Regex("""Restored (\d+) items""")
private val LEGACY_SYNC_CONFLICTS_RU = Regex("""Синхронизация завершена \(объектов: (\d+), конфликтов: (\d+)\)""")
private val LEGACY_SYNC_CONFLICTS_EN = Regex("""Sync completed \((\d+) items, (\d+) conflicts\)""")
private val LEGACY_SYNC_OK_RU = Regex("""Синхронизация завершена \(объектов: (\d+)\)""")
private val LEGACY_SYNC_OK_EN = Regex("""Sync completed \((\d+) items\)""")
private val LEGACY_JARGON_TERM_REGEX = Regex(
    """\b(SAF|OAuth|E2EE|PBKDF2|AES-256-GCM|WebDAV)\b""",
    RegexOption.IGNORE_CASE
)

private fun humanizeCalendarMessage(raw: String, isOfflineFlavor: Boolean): String {
    if (raw.contains("в этой сборке", ignoreCase = true) ||
        raw.contains("in this build", ignoreCase = true) ||
        raw.contains("WebDAV transport is not configured", ignoreCase = true)
    ) {
        return cloudSignInUnavailableMessage(isOfflineFlavor)
    }
    LEGACY_VAULT_SAVED_RU.matchEntire(raw)?.let { m ->
        return "Зашифрованная копия сохранена (записей: ${m.groupValues[1]})"
    }
    LEGACY_VAULT_SAVED_EN.matchEntire(raw)?.let { m ->
        return "Encrypted backup saved (${m.groupValues[1]} entries)"
    }
    LEGACY_VAULT_RESTORED_RU.matchEntire(raw)?.let { m ->
        return "Восстановлено записей: ${m.groupValues[1]}"
    }
    LEGACY_VAULT_RESTORED_EN.matchEntire(raw)?.let { m ->
        return "Restored ${m.groupValues[1]} entries"
    }
    LEGACY_SYNC_CONFLICTS_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]}, конфликтов: ${m.groupValues[2]})"
    }
    LEGACY_SYNC_CONFLICTS_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries, ${m.groupValues[2]} conflicts)"
    }
    LEGACY_SYNC_OK_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]})"
    }
    LEGACY_SYNC_OK_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries)"
    }
    return raw
        .replace("снимка синхронизации", "копии синхронизации", ignoreCase = true)
        .replace("снимок синхронизации", "копию синхронизации", ignoreCase = true)
        .replace("снимок", "копия", ignoreCase = true)
        .replace("sync snapshot", "sync copy", ignoreCase = true)
        .replace(LEGACY_JARGON_TERM_REGEX) { match ->
            when (match.value.uppercase(Locale.ROOT)) {
                "SAF" -> navLocalized("локальная папка", "local folder")
                "OAUTH" -> navLocalized("вход в облако", "cloud sign-in")
                "WEBDAV" -> navLocalized("сервер синхронизации", "sync server")
                "E2EE", "AES-256-GCM" -> navLocalized("шифрование", "encryption")
                "PBKDF2" -> navLocalized("пароль", "passphrase")
                else -> match.value
            }
        }
}

@Composable
fun PharosCalendarApp(
    viewModel: CalendarViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    pendingDeepLink: PharosDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    val legacyEvent = remember(pendingDeepLink) {
        pendingDeepLink?.let { DeepLinkEvent.next(it) }
    }
    PharosCalendarAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = legacyEvent,
        onDeepLinkConsumed = { onDeepLinkConsumed() },
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange
    )
}

@Composable
fun PharosCalendarApp(
    viewModel: CalendarViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>?,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    PharosCalendarAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = deepLinkEvent,
        onDeepLinkConsumed = onDeepLinkConsumed,
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PharosCalendarAppImpl(
    viewModel: CalendarViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>? = null,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_CALENDAR_REPO_NAME,
            currentVersion = BuildConfig.VERSION_NAME,
            isOfflineEdition = isOfflineFlavor,
            auditLogger = PersistentNetworkAudit.getOrCreate(appContext)
        )
    }
    var updateIntervalDays by remember(updatePreferences) {
        mutableIntStateOf(updatePreferences.getIntervalDays())
    }
    var updateLastCheckedMillis by remember(updatePreferences) {
        mutableLongStateOf(updatePreferences.getLastCheckEpochMs())
    }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingUpdateRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    var showYearHeatmap by rememberSaveable { mutableStateOf(false) }
    var showDatePickerSheet by rememberSaveable { mutableStateOf(false) }
    var showQuickEntrySheet by rememberSaveable { mutableStateOf(false) }
    var showFreeSlotFinderSheet by rememberSaveable { mutableStateOf(false) }
    var showCalendarManagerSheet by rememberSaveable { mutableStateOf(false) }
    var showVaultBackupDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }
    var selectedOccurrence by remember { mutableStateOf<ExpandedOccurrence?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<CalendarEvent?>(null) }
    var editorInitialDate by remember { mutableStateOf(uiState.selectedDate) }
    var editorInitialStartMinutes by remember { mutableStateOf<Int?>(null) }
    var editorSessionKey by remember { mutableLongStateOf(0L) }
    var didRequestPermissions by rememberSaveable { mutableStateOf(false) }
    var lastHandledDeepLinkId by rememberSaveable { mutableStateOf(-1L) }

    var pendingVaultUri by remember { mutableStateOf<Uri?>(null) }
    var passphraseDialogMode by remember { mutableStateOf<PassphraseDialogMode?>(null) }
    var syncAfterPassphrase by remember { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }

    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)

    DisposableEffect(Unit) {
        onDispose {
            syncPassphrase?.fill('\u0000')
            syncPassphrase = null
        }
    }

    val clearAllOverlays: () -> Unit = {
        showAuditLog = false
        showCloudSync = false
        showHelpGuide = false
        showYearHeatmap = false
        showDatePickerSheet = false
        showQuickEntrySheet = false
        showFreeSlotFinderSheet = false
        showCalendarManagerSheet = false
        showVaultBackupDialog = false
        showAboutSheet = false
        pendingUpdateRelease = null
        selectedOccurrence = null
        showEditor = false
        editingEvent = null
        pendingVaultUri = null
        passphraseDialogMode = null
        syncAfterPassphrase = false
    }

    val openEditor: (CalendarEvent?, LocalDate, Int?) -> Unit = { event, date, startMinutes ->
        editorSessionKey += 1L
        editingEvent = event
        editorInitialDate = date
        editorInitialStartMinutes = startMinutes
        showEditor = true
    }

    val editorOverlayState = if (showEditor) {
        EditorOverlayState(
            sessionKey = editorSessionKey,
            initialEvent = editingEvent,
            initialDate = editorInitialDate,
            initialStartMinutes = editorInitialStartMinutes
        )
    } else {
        null
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.READ_CALENDAR)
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

    val importIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importIcsFromUri(uri)
        }
    }

    val exportIcsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/calendar")
    ) { uri ->
        if (uri != null) {
            viewModel.exportIcsToUri(uri)
        }
    }

    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = PassphraseDialogMode.EXPORT_VAULT
        }
    }

    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingVaultUri = uri
            passphraseDialogMode = PassphraseDialogMode.IMPORT_VAULT
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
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
        val rawMessage = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(humanizeCalendarMessage(rawMessage, isOfflineFlavor))
        viewModel.clearSnackbar()
    }

    LaunchedEffect(deepLinkEvent?.id) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) return@LaunchedEffect
        lastHandledDeepLinkId = event.id
        when (val link = event.link) {
            is PharosDeepLink.OpenCalendarDate -> {
                clearAllOverlays()
                val epochDay = link.epochDay
                val targetDate = if (epochDay != null) {
                    safeEpochDayToLocalDate(epochDay)
                } else {
                    LocalDate.now()
                }
                if (targetDate != null) {
                    viewModel.selectDate(targetDate)
                    if (uiState.activeTab == PharosCalendarTab.SETTINGS) {
                        viewModel.selectTab(PharosCalendarTab.AGENDA)
                    }
                }
            }
            is PharosDeepLink.CreateCalendarEvent -> {
                clearAllOverlays()
                val epochDay = link.epochDay
                val resolvedDate = if (epochDay != null) {
                    safeEpochDayToLocalDate(epochDay)
                } else {
                    uiState.selectedDate
                }
                if (resolvedDate != null) {
                    if (epochDay != null) {
                        viewModel.selectDate(resolvedDate)
                    }
                    val title = link.title?.trim().orEmpty()
                    val prefill = if (title.isNotEmpty()) {
                        val defaultCalendar = uiState.calendars.firstOrNull {
                            it.source == CalendarSource.LOCAL && it.isWritable && it.isDefault
                        } ?: uiState.calendars.firstOrNull {
                            it.source == CalendarSource.LOCAL && it.isWritable
                        }
                        val zone = ZoneId.systemDefault()
                        val nowHour = LocalTime.now(zone).hour
                        val startHour = if (nowHour < 23) nowHour + 1 else DEFAULT_DEEP_LINK_FALLBACK_HOUR
                        val startZdt = resolvedDate.atTime(startHour, 0).atZone(zone)
                        val endZdt = startZdt.plusHours(DEFAULT_DEEP_LINK_DURATION_HOURS)
                        CalendarEvent(
                            id = "",
                            uid = "${UUID.randomUUID()}@pharos.local",
                            calendarId = defaultCalendar?.id ?: DEFAULT_LOCAL_CALENDAR_ID,
                            title = title,
                            startEpochMillis = startZdt.toInstant().toEpochMilli(),
                            endEpochMillis = endZdt.toInstant().toEpochMilli(),
                            timeZoneId = zone.id,
                            isAllDay = false,
                            reminderMinutes = uiState.preferences.defaultReminderMinutes.takeIf { it >= 0 },
                            colorArgb = defaultCalendar?.colorArgb ?: DEFAULT_LOCAL_CALENDAR_COLOR_ARGB,
                            source = CalendarSource.LOCAL
                        )
                    } else {
                        null
                    }
                    openEditor(prefill, resolvedDate, null)
                }
            }
            else -> Unit
        }
        latestOnDeepLinkConsumed(event.id)
    }

    val linkCopiedMessage = stringResource(R.string.snackbar_link_copied)
    val copiedMessage = stringResource(R.string.snackbar_copied)
    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )

    val showNotice: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            showNotice(linkCopiedMessage)
        }
    }

    val updateUpToDateMsg = navLocalized(
        ru = "Установлена актуальная версия",
        en = "You're up to date"
    )
    val updateOfflineDisabledMsg = navLocalized(
        ru = "Проверка обновлений отключена в офлайн-версии",
        en = "Update checks are disabled in the offline edition"
    )
    val updateCheckFailedMsg = navLocalized(
        ru = "Не удалось проверить обновления. Попробуйте позже.",
        en = "Could not check for updates. Please try again later."
    )
    val updateSkippedMsg = navLocalized(
        ru = "Проверка обновлений пропущена по расписанию",
        en = "Update check skipped by schedule"
    )
    val updateInvalidUrlMsg = navLocalized(
        ru = "Недопустимая ссылка на релиз",
        en = "Invalid release link"
    )
    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val release = outcome.release
                val versionLabel = release.versionName.ifBlank { release.tagName }
                updateStatusMessage = navLocalized(
                    ru = "Доступно обновление: $versionLabel",
                    en = "Update available: $versionLabel"
                )
                val isDismissed = release.tagName == updatePreferences.getDismissedTag()
                if (force || !isDismissed) {
                    pendingUpdateRelease = release
                }
            }

            is UpdateCheckOutcome.UpToDate -> {
                updateStatusMessage = updateUpToDateMsg
                if (force) {
                    showNotice(updateUpToDateMsg)
                }
            }

            is UpdateCheckOutcome.SkippedInterval -> {
                if (force) {
                    updateStatusMessage = updateSkippedMsg
                }
            }

            is UpdateCheckOutcome.DisabledInOfflineEdition -> {
                updateStatusMessage = updateOfflineDisabledMsg
            }

            is UpdateCheckOutcome.Failure -> {
                if (force) {
                    updateStatusMessage = updateCheckFailedMsg
                    showNotice(updateCheckFailedMsg)
                }
            }
        }
    }
    val latestHandleUpdateOutcome by rememberUpdatedState(handleUpdateOutcome)

    LaunchedEffect(Unit) {
        if (!isOfflineFlavor) {
            isCheckingUpdate = true
            try {
                val outcome = withContext(Dispatchers.IO) {
                    updateChecker.checkIfScheduled(updatePreferences)
                }
                latestHandleUpdateOutcome(outcome, false)
            } finally {
                isCheckingUpdate = false
            }
        }
    }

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

    val hasOverlayWithSnackbar = showCloudSync || showAuditLog

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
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
                                        imageVector = Icons.Rounded.Schedule,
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
                snackbarHost = {
                    if (!hasOverlayWithSnackbar) {
                        SnackbarHost(hostState = snackbarHostState)
                    }
                },
                navItems = navItems,
                selectedNavId = uiState.activeTab.name,
                onNavSelect = { id ->
                    val target = PharosCalendarTab.entries.firstOrNull { it.name == id }
                        ?: return@PharosScaffold
                    if (target != uiState.activeTab) {
                        haptics.tick()
                        viewModel.selectTab(target)
                    }
                }
            ) { innerPadding ->
                PharosTabContainer(
                    selectedTab = uiState.activeTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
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
                            CalendarSettingsScreen(
                                editionLabel = editionLabel,
                                versionName = BuildConfig.VERSION_NAME,
                                isOfflineFlavor = isOfflineFlavor,
                                preferences = uiState.preferences,
                                onPreferencesChange = { next ->
                                    haptics.tick()
                                    viewModel.updatePreferences(next)
                                },
                                calendarsCount = uiState.calendars.size,
                                eventsCount = uiState.allEvents.count { it.source == CalendarSource.LOCAL },
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                dynamicColor = dynamicColor,
                                onDynamicColorChange = onDynamicColorChange,
                                hapticsEnabled = hapticsEnabled,
                                onHapticsEnabledChange = onHapticsEnabledChange,
                                screenProtectionEnabled = screenProtectionEnabled,
                                onScreenProtectionChange = onScreenProtectionChange,
                                onOpenCalendarManager = {
                                    haptics.tick()
                                    showCalendarManagerSheet = true
                                },
                                onImportIcs = {
                                    haptics.tick()
                                    importIcsLauncher.launch(ICS_IMPORT_MIME_TYPES)
                                },
                                onExportIcs = {
                                    haptics.tick()
                                    exportIcsLauncher.launch(DEFAULT_ICS_FILENAME)
                                },
                                onOpenCloudSync = {
                                    haptics.tick()
                                    viewModel.refreshSyncState(
                                        passphraseConfigured = syncPassphrase?.isNotEmpty() == true
                                    )
                                    showCloudSync = true
                                },
                                onOpenVaultBackup = {
                                    haptics.tick()
                                    showVaultBackupDialog = true
                                },
                                onOpenAuditLog = {
                                    haptics.tick()
                                    showAuditLog = true
                                },
                                onOpenDonation = {
                                    openLinkWithFallback(SupportLinks.DONATION_URL)
                                },
                                onOpenAbout = { showAboutSheet = true },
                                onOpenHelpGuide = { showHelpGuide = true },
                                updateIntervalDays = updateIntervalDays,
                                updateLastCheckedMillis = updateLastCheckedMillis,
                                isCheckingUpdate = isCheckingUpdate,
                                updateStatusMessage = updateStatusMessage,
                                onUpdateIntervalChange = { days ->
                                    updatePreferences.setIntervalDays(days)
                                    updateIntervalDays = updatePreferences.getIntervalDays()
                                },
                                onCheckUpdateNow = {
                                    if (isOfflineFlavor) {
                                        updateStatusMessage = updateOfflineDisabledMsg
                                    } else if (!isCheckingUpdate) {
                                        scope.launch {
                                            isCheckingUpdate = true
                                            try {
                                                val outcome = withContext(Dispatchers.IO) {
                                                    val result = updateChecker.checkForUpdate()
                                                    if (result !is UpdateCheckOutcome.DisabledInOfflineEdition) {
                                                        updatePreferences.setLastCheckEpochMs(System.currentTimeMillis())
                                                    }
                                                    result
                                                }
                                                latestHandleUpdateOutcome(outcome, true)
                                            } finally {
                                                isCheckingUpdate = false
                                            }
                                        }
                                    }
                                },
                                onOpenReleasesPage = {
                                    openLinkWithFallback(PHAROS_CALENDAR_RELEASES_URL)
                                },
                                onShowMessage = showNotice
                            )
                        }
                    }
                }
            }

            PharosOverlayHost(visible = showYearHeatmap) {
                BackHandler(enabled = showYearHeatmap) { showYearHeatmap = false }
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

            PharosStateOverlayHost(
                targetState = editorOverlayState,
                contentKey = { it?.sessionKey }
            ) { editorState ->
                EventEditorScreen(
                    initialEvent = editorState.initialEvent,
                    initialDate = editorState.initialDate,
                    initialStartMinutes = editorState.initialStartMinutes,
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

            PharosOverlayHost(visible = showHelpGuide) {
                BackHandler(enabled = showHelpGuide) { showHelpGuide = false }
                CalendarHelpGuideScreen(
                    onBack = { showHelpGuide = false }
                )
            }

            PharosOverlayHost(visible = showCloudSync) {
                BackHandler(enabled = showCloudSync) { showCloudSync = false }
                SyncSetupScreen(
                    state = syncSetupState,
                    onBack = { showCloudSync = false },
                    onConnectGoogleDrive = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onConnectYandexDisk = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onOpenWebDavSetup = {
                        haptics.tick()
                        showNotice(cloudSignInUnavailableMessage(isOfflineFlavor))
                    },
                    onPickSafFolder = {
                        haptics.tick()
                        safFolderLauncher.launch(null)
                    },
                    onDisconnect = {
                        haptics.warning()
                        syncPassphrase?.fill('\u0000')
                        syncPassphrase = null
                        viewModel.disconnectSync()
                    },
                    onSyncNow = {
                        haptics.tick()
                        if (syncSetupState.activeProvider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
                            safFolderLauncher.launch(null)
                        } else {
                            val currentPassphrase = syncPassphrase
                            if (currentPassphrase == null || currentPassphrase.isEmpty()) {
                                syncAfterPassphrase = true
                                passphraseDialogMode = PassphraseDialogMode.SYNC
                            } else {
                                val syncCopy = currentPassphrase.copyOf()
                                try {
                                    viewModel.syncNowWithSaf(syncCopy)
                                } finally {
                                    syncCopy.fill('\u0000')
                                }
                            }
                        }
                    },
                    onSetupPassphrase = {
                        haptics.tick()
                        syncAfterPassphrase = false
                        passphraseDialogMode = PassphraseDialogMode.SYNC
                    },
                    onToggleWifiOnly = viewModel::toggleWifiOnly,
                    onToggleChargingOnly = viewModel::toggleChargingOnly,
                    onOpenConflicts = {
                        haptics.tick()
                        viewModel.refreshSyncState(
                            passphraseConfigured = syncPassphrase?.isNotEmpty() == true
                        )
                    },
                    onOpenAuditLog = {
                        haptics.tick()
                        showAuditLog = true
                    }
                )
            }

            PharosOverlayHost(visible = showAuditLog) {
                BackHandler(enabled = showAuditLog) { showAuditLog = false }
                NetworkAuditLogScreen(
                    entries = auditEntries,
                    onBack = { showAuditLog = false },
                    onClearLog = viewModel::clearAuditLog
                )
            }

            if (hasOverlayWithSnackbar) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                )
            }
        }

    if (showCalendarManagerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCalendarManagerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarManagerSheetContent(
                calendars = uiState.calendars,
                showBirthdays = uiState.preferences.showBirthdays,
                showSystemCalendars = uiState.preferences.showSystemCalendars,
                onToggleCalendarVisibility = { calendar, visible ->
                    haptics.tick()
                    viewModel.toggleCalendarVisibility(calendar, visible)
                },
                onToggleShowBirthdays = { checked ->
                    haptics.tick()
                    viewModel.updatePreferences(uiState.preferences.copy(showBirthdays = checked))
                },
                onToggleShowSystemCalendars = { checked ->
                    haptics.tick()
                    viewModel.updatePreferences(uiState.preferences.copy(showSystemCalendars = checked))
                },
                onCreateCalendar = { name, colorArgb ->
                    haptics.tick()
                    viewModel.createLocalCalendar(name, colorArgb)
                },
                onUpdateCalendar = { calendar, name, colorArgb ->
                    haptics.tick()
                    viewModel.updateLocalCalendar(calendar, name, colorArgb)
                },
                onDeleteCalendar = { calendar ->
                    haptics.tick()
                    viewModel.deleteLocalCalendar(calendar)
                },
                onDismiss = { showCalendarManagerSheet = false }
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
                    val cleanPrefill = prefill.copy(
                        id = "",
                        reminderMinutes = prefill.reminderMinutes?.takeIf { it >= 0 }
                    )
                    openEditor(cleanPrefill, uiState.selectedDate, null)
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

    if (showVaultBackupDialog) {
        VaultBackupActionDialog(
            onExport = {
                haptics.tick()
                showVaultBackupDialog = false
                exportVaultLauncher.launch(DEFAULT_VAULT_FILENAME)
            },
            onImport = {
                haptics.tick()
                showVaultBackupDialog = false
                importVaultLauncher.launch(VAULT_IMPORT_MIME_TYPES)
            },
            onDismiss = { showVaultBackupDialog = false }
        )
    }

    val activePassphraseMode = passphraseDialogMode
    if (activePassphraseMode != null) {
        VaultPassphraseDialog(
            mode = activePassphraseMode,
            onDismiss = {
                passphraseDialogMode = null
                pendingVaultUri = null
                syncAfterPassphrase = false
            },
            onConfirm = { chars ->
                val targetUri = pendingVaultUri
                val shouldSyncNow = syncAfterPassphrase
                passphraseDialogMode = null
                pendingVaultUri = null
                syncAfterPassphrase = false
                try {
                    when (activePassphraseMode) {
                        PassphraseDialogMode.EXPORT_VAULT -> {
                            if (targetUri != null) {
                                viewModel.exportVaultToUri(targetUri, chars)
                            }
                        }
                        PassphraseDialogMode.IMPORT_VAULT -> {
                            if (targetUri != null) {
                                viewModel.importVaultFromUri(targetUri, chars)
                            }
                        }
                        PassphraseDialogMode.SYNC -> {
                            syncPassphrase?.fill('\u0000')
                            syncPassphrase = chars.copyOf()
                            viewModel.refreshSyncState(passphraseConfigured = true)
                            if (shouldSyncNow) {
                                val activePass = syncPassphrase
                                if (activePass != null && activePass.isNotEmpty()) {
                                    val syncCopy = activePass.copyOf()
                                    try {
                                        viewModel.syncNowWithSaf(syncCopy)
                                    } finally {
                                        syncCopy.fill('\u0000')
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    chars.fill('\u0000')
                }
            }
        )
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
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    showNotice(copiedMessage)
                }
            )
        }
    }

    val activeUpdateRelease = pendingUpdateRelease
    if (activeUpdateRelease != null) {
        PharosUpdateChangelogDialog(
            currentVersion = BuildConfig.VERSION_NAME,
            releaseTitle = activeUpdateRelease.title.ifBlank { activeUpdateRelease.tagName },
            releaseVersion = activeUpdateRelease.versionName.ifBlank { activeUpdateRelease.tagName },
            publishedAt = activeUpdateRelease.publishedAtIso,
            changelogText = activeUpdateRelease.sanitizedChangelog,
            onOpenRelease = {
                val safeUrl = validateGitHubReleaseUrl(activeUpdateRelease.htmlUrl)
                pendingUpdateRelease = null
                if (safeUrl == null) {
                    showNotice(updateInvalidUrlMsg)
                } else {
                    openLinkWithFallback(safeUrl)
                }
            },
            onSkipVersion = {
                updatePreferences.setDismissedTag(activeUpdateRelease.tagName)
                pendingUpdateRelease = null
            },
            onDismiss = {
                pendingUpdateRelease = null
            }
        )
    }
    }
}

private fun validateGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = Uri.parse(trimmed)
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path ?: return null
    val encodedPath = uri.encodedPath?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "https") return null
    if (host != ALLOWED_RELEASE_HOST) return null
    if (uri.userInfo != null) return null
    if (uri.port != -1 && uri.port != 443) return null
    if (!path.startsWith(ALLOWED_RELEASE_PATH_PREFIX, ignoreCase = true)) return null
    if (encodedPath.contains("..") ||
        encodedPath.contains("%2e") ||
        encodedPath.contains("%2f") ||
        encodedPath.contains("%5c")
    ) {
        return null
    }
    return trimmed
}

@Composable
private fun VaultBackupActionDialog(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.cal_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                Text(
                    text = stringResource(R.string.cal_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.cal_vault_action_export),
                        subtitle = stringResource(R.string.cal_vault_action_export_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize)
                            )
                        },
                        onClick = onExport
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.cal_vault_action_import),
                        subtitle = stringResource(R.string.cal_vault_action_import_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize)
                            )
                        },
                        onClick = onImport
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun VaultPassphraseDialog(
    mode: PassphraseDialogMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val minLength = CalendarSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    DisposableEffect(mode) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    val requiresConfirm = mode == PassphraseDialogMode.EXPORT_VAULT
    val requiresMinLength = mode != PassphraseDialogMode.IMPORT_VAULT
    val isTooShort = requiresMinLength && passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> passphrase.length >= minLength && passphrase == confirmPassphrase
        PassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        PassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }

    val titleRes = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> R.string.cal_passphrase_export_title
        PassphraseDialogMode.IMPORT_VAULT -> R.string.cal_passphrase_import_title
        PassphraseDialogMode.SYNC -> R.string.cal_passphrase_sync_title
    }
    val bodyText = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> stringResource(R.string.cal_passphrase_export_body, minLength)
        PassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.cal_passphrase_import_body)
        PassphraseDialogMode.SYNC -> navLocalized(
            ru = "Хранится только в памяти для шифрования резервной копии синхронизации (минимум $minLength символов).",
            en = "Kept in memory only to encrypt your sync copy (at least $minLength characters)."
        )
    }
    val confirmRes = when (mode) {
        PassphraseDialogMode.EXPORT_VAULT -> R.string.cal_passphrase_export_confirm
        PassphraseDialogMode.IMPORT_VAULT -> R.string.cal_passphrase_import_confirm
        PassphraseDialogMode.SYNC -> R.string.cal_passphrase_continue
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.cal_passphrase_label)) },
                    singleLine = true,
                    isError = isTooShort,
                    supportingText = if (isTooShort) {
                        { Text(stringResource(R.string.cal_passphrase_min_length, minLength)) }
                    } else {
                        null
                    },
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (visible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (visible) R.string.cal_passphrase_hide_cd else R.string.cal_passphrase_show_cd
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
                if (requiresConfirm) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text(stringResource(R.string.cal_passphrase_confirm_label)) },
                        singleLine = true,
                        isError = isMismatch,
                        supportingText = if (isMismatch) {
                            { Text(stringResource(R.string.cal_passphrase_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = if (visible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    confirmPassphrase = ""
                    try {
                        onConfirm(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            ) {
                Text(stringResource(confirmRes))
            }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss) {
                Text(stringResource(R.string.editor_action_cancel))
            }
        }
    )
}

private fun safeEpochDayToLocalDate(epochDay: Long): LocalDate? =
    runCatching { LocalDate.ofEpochDay(epochDay) }
        .getOrNull()
        ?.let { date ->
            val boundedYear = date.year.coerceIn(MIN_DEEP_LINK_YEAR, MAX_DEEP_LINK_YEAR)
            if (date.year == boundedYear) date else date.withYear(boundedYear)
        }

private fun hasRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
