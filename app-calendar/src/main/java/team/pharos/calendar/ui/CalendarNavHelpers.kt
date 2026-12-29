package team.pharos.calendar.ui

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.sync.SyncProviderType
import team.pharos.sync.ui.SyncSetupUiState
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.UpdateCheckOutcome

internal const val CALENDAR_DEFAULT_ICS_FILENAME = "pharos-calendar.ics"
internal const val CALENDAR_DEFAULT_VAULT_FILENAME = "pharos-calendar.phvault"
internal const val CALENDAR_FLAVOR_OFFLINE = "offline"
internal const val CALENDAR_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosCalendar/releases"

private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosCalendar/"
private const val DEFAULT_LOCAL_CALENDAR_ID = "local:1"
private const val DEFAULT_LOCAL_CALENDAR_COLOR_ARGB: Int = 0xFF0F766E.toInt()
private const val MIN_DEEP_LINK_YEAR = 1970
private const val MAX_DEEP_LINK_YEAR = 2100
private const val DEFAULT_DEEP_LINK_FALLBACK_HOUR = 9
private const val DEFAULT_DEEP_LINK_DURATION_HOURS = 1L

internal val CALENDAR_ICS_IMPORT_MIME_TYPES = arrayOf("text/calendar", "application/ics", "*/*")
internal val CALENDAR_VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")

internal enum class CalendarPassphraseDialogMode {
    EXPORT_VAULT,
    IMPORT_VAULT,
    SYNC
}

internal enum class CalendarTopBarOverflowAction {
    FREE_SLOT_FINDER,
    YEAR_HEATMAP,
    CLOUD_SYNC,
    HELP_GUIDE
}

@Immutable
internal data class CalendarEditorOverlayState(
    val sessionKey: Long,
    val initialEvent: CalendarEvent?,
    val initialDate: LocalDate,
    val initialStartMinutes: Int?
)

@Immutable
internal data class CalendarUpdateOutcomeUi(
    val statusMessage: String? = null,
    val noticeMessage: String? = null,
    val releaseToPrompt: GitHubReleaseInfo? = null
)

internal fun hasUpcomingCalendarEvents(
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    today: LocalDate
): Boolean = occurrencesByDate.any { (date, occurrences) ->
    !date.isBefore(today) && occurrences.isNotEmpty()
}

internal fun isCalendarEmptyStateCtaVisible(
    activeTab: PharosCalendarTab,
    isLoading: Boolean,
    isSearching: Boolean = false,
    hasUpcomingEvents: Boolean = false,
    hasSelectedDayEvents: Boolean = false
): Boolean {
    if (isLoading) return false
    return when (activeTab) {
        PharosCalendarTab.AGENDA -> !isSearching && !hasUpcomingEvents
        PharosCalendarTab.MONTH -> !hasSelectedDayEvents
        PharosCalendarTab.GRID -> false
        PharosCalendarTab.SETTINGS -> false
    }
}

internal fun shouldShowCalendarFab(
    activeTab: PharosCalendarTab,
    isLoading: Boolean = false,
    isSearching: Boolean = false,
    hasUpcomingEvents: Boolean = true,
    hasSelectedDayEvents: Boolean = true,
    hasActiveOverlay: Boolean = false
): Boolean {
    if (activeTab == PharosCalendarTab.SETTINGS) return false
    if (hasActiveOverlay) return false
    if (isCalendarEmptyStateCtaVisible(
            activeTab = activeTab,
            isLoading = isLoading,
            isSearching = isSearching,
            hasUpcomingEvents = hasUpcomingEvents,
            hasSelectedDayEvents = hasSelectedDayEvents
        )
    ) {
        return false
    }
    val isLoadingEmptyTab = isLoading && when (activeTab) {
        PharosCalendarTab.AGENDA -> !hasUpcomingEvents
        PharosCalendarTab.MONTH -> !hasSelectedDayEvents
        PharosCalendarTab.GRID -> false
        PharosCalendarTab.SETTINGS -> false
    }
    return !isLoadingEmptyTab
}

internal fun calendarTopBarOverflowActions(
    activeTab: PharosCalendarTab
): List<CalendarTopBarOverflowAction> = when (activeTab) {
    PharosCalendarTab.SETTINGS -> emptyList()
    PharosCalendarTab.AGENDA,
    PharosCalendarTab.MONTH,
    PharosCalendarTab.GRID -> listOf(
        CalendarTopBarOverflowAction.FREE_SLOT_FINDER,
        CalendarTopBarOverflowAction.YEAR_HEATMAP,
        CalendarTopBarOverflowAction.CLOUD_SYNC,
        CalendarTopBarOverflowAction.HELP_GUIDE
    )
}

internal fun calendarNavLocalized(
    ru: String,
    en: String,
    locale: Locale = Locale.getDefault()
): String = if (locale.language.equals("ru", ignoreCase = true)) ru else en

internal fun calendarUpdateOfflineMessage(locale: Locale = Locale.getDefault()): String =
    calendarNavLocalized(
        ru = "Проверка обновлений отключена в офлайн-версии",
        en = "Update checks are disabled in the offline edition",
        locale = locale
    )

internal fun resolveCalendarUpdateOutcome(
    outcome: UpdateCheckOutcome,
    force: Boolean,
    dismissedTag: String?,
    locale: Locale = Locale.getDefault()
): CalendarUpdateOutcomeUi = when (outcome) {
    is UpdateCheckOutcome.UpdateAvailable -> {
        val release = outcome.release
        val versionLabel = release.versionName.ifBlank { release.tagName }
        val status = calendarNavLocalized(
            ru = "Доступно обновление: $versionLabel",
            en = "Update available: $versionLabel",
            locale = locale
        )
        val shouldPrompt = force || release.tagName != dismissedTag
        CalendarUpdateOutcomeUi(
            statusMessage = status,
            releaseToPrompt = if (shouldPrompt) release else null
        )
    }

    is UpdateCheckOutcome.UpToDate -> {
        val msg = calendarNavLocalized("Установлена актуальная версия", "You're up to date", locale)
        CalendarUpdateOutcomeUi(
            statusMessage = msg,
            noticeMessage = if (force) msg else null
        )
    }

    is UpdateCheckOutcome.SkippedInterval -> {
        val msg = if (force) {
            calendarNavLocalized(
                ru = "Проверка обновлений пропущена по расписанию",
                en = "Update check skipped by schedule",
                locale = locale
            )
        } else {
            null
        }
        CalendarUpdateOutcomeUi(statusMessage = msg)
    }

    is UpdateCheckOutcome.DisabledInOfflineEdition -> CalendarUpdateOutcomeUi(
        statusMessage = calendarUpdateOfflineMessage(locale)
    )

    is UpdateCheckOutcome.Failure -> {
        val msg = if (force) {
            calendarNavLocalized(
                ru = "Не удалось проверить обновления. Попробуйте позже.",
                en = "Could not check for updates. Please try again later.",
                locale = locale
            )
        } else {
            null
        }
        CalendarUpdateOutcomeUi(
            statusMessage = msg,
            noticeMessage = msg
        )
    }
}

internal fun cloudSignInUnavailableMessage(
    isOfflineFlavor: Boolean,
    locale: Locale = Locale.getDefault()
): String = if (isOfflineFlavor) {
    calendarNavLocalized(
        ru = "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup.",
        locale = locale
    )
} else {
    calendarNavLocalized(
        ru = "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup.",
        locale = locale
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

internal fun humanizeCalendarMessage(
    raw: String,
    isOfflineFlavor: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    if (raw.contains("в этой сборке", ignoreCase = true) ||
        raw.contains("in this build", ignoreCase = true) ||
        raw.contains("WebDAV transport is not configured", ignoreCase = true)
    ) {
        return cloudSignInUnavailableMessage(isOfflineFlavor, locale)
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
                "SAF" -> calendarNavLocalized("локальная папка", "local folder", locale)
                "OAUTH" -> calendarNavLocalized("вход в облако", "cloud sign-in", locale)
                "WEBDAV" -> calendarNavLocalized("сервер синхронизации", "sync server", locale)
                "E2EE", "AES-256-GCM" -> calendarNavLocalized("шифрование", "encryption", locale)
                "PBKDF2" -> calendarNavLocalized("пароль", "passphrase", locale)
                else -> match.value
            }
        }
}

internal fun safeEpochDayToLocalDate(epochDay: Long): LocalDate? =
    runCatching { LocalDate.ofEpochDay(epochDay) }
        .getOrNull()
        ?.let { date ->
            val boundedYear = date.year.coerceIn(MIN_DEEP_LINK_YEAR, MAX_DEEP_LINK_YEAR)
            if (date.year == boundedYear) date else date.withYear(boundedYear)
        }

internal fun validateCalendarGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path ?: return null
    val encodedPath = uri.rawPath?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "https") return null
    if (host != ALLOWED_RELEASE_HOST) return null
    if (uri.userInfo != null || uri.rawUserInfo != null) return null
    if (uri.rawAuthority?.contains('@') == true) return null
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

internal fun buildDeepLinkPrefillEvent(
    rawTitle: String?,
    resolvedDate: LocalDate,
    calendars: List<CalendarDescriptor>,
    defaultReminderMinutes: Int,
    zone: ZoneId = ZoneId.systemDefault(),
    nowHour: Int = LocalTime.now(zone).hour
): CalendarEvent? {
    val title = rawTitle?.trim().orEmpty()
    if (title.isEmpty()) return null
    val defaultCalendar = calendars.firstOrNull {
        it.source == CalendarSource.LOCAL && it.isWritable && it.isDefault
    } ?: calendars.firstOrNull {
        it.source == CalendarSource.LOCAL && it.isWritable
    }
    val startHour = if (nowHour < 23) nowHour + 1 else DEFAULT_DEEP_LINK_FALLBACK_HOUR
    val startZdt = resolvedDate.atTime(startHour, 0).atZone(zone)
    val endZdt = startZdt.plusHours(DEFAULT_DEEP_LINK_DURATION_HOURS)
    return CalendarEvent(
        id = "",
        uid = "${UUID.randomUUID()}@pharos.local",
        calendarId = defaultCalendar?.id ?: DEFAULT_LOCAL_CALENDAR_ID,
        title = title,
        startEpochMillis = startZdt.toInstant().toEpochMilli(),
        endEpochMillis = endZdt.toInstant().toEpochMilli(),
        timeZoneId = zone.id,
        isAllDay = false,
        reminderMinutes = defaultReminderMinutes.takeIf { it >= 0 },
        colorArgb = defaultCalendar?.colorArgb ?: DEFAULT_LOCAL_CALENDAR_COLOR_ARGB,
        source = CalendarSource.LOCAL
    )
}

internal fun hasCalendarRuntimePermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

@Stable
internal class CalendarNavOverlayController(initialSelectedDate: LocalDate) {
    var overflowMenuExpanded by mutableStateOf(false)
    var showYearHeatmap by mutableStateOf(false)
    var showDatePickerSheet by mutableStateOf(false)
    var showQuickEntrySheet by mutableStateOf(false)
    var showFreeSlotFinderSheet by mutableStateOf(false)
    var showCalendarManagerSheet by mutableStateOf(false)
    var showVaultBackupDialog by mutableStateOf(false)
    var showCloudSync by mutableStateOf(false)
    var showAuditLog by mutableStateOf(false)
    var showHelpGuide by mutableStateOf(false)
    var showAboutSheet by mutableStateOf(false)
    var selectedOccurrence by mutableStateOf<ExpandedOccurrence?>(null)
    var showEditor by mutableStateOf(false)
    var editingEvent by mutableStateOf<CalendarEvent?>(null)
    var editorInitialDate by mutableStateOf(initialSelectedDate)
    var editorInitialStartMinutes by mutableStateOf<Int?>(null)
    var editorSessionKey by mutableLongStateOf(0L)
    var pendingVaultUri by mutableStateOf<Uri?>(null)
    var passphraseDialogMode by mutableStateOf<CalendarPassphraseDialogMode?>(null)
    var syncAfterPassphrase by mutableStateOf(false)
    var syncPassphrase by mutableStateOf<CharArray?>(null)
    var pendingUpdateRelease by mutableStateOf<GitHubReleaseInfo?>(null)

    val hasFullscreenOverlay: Boolean
        get() = showYearHeatmap || showEditor || showHelpGuide || showCloudSync || showAuditLog

    val hasOverlayWithSnackbar: Boolean
        get() = showCloudSync || showAuditLog

    val isSyncPassphraseConfigured: Boolean
        get() = syncPassphrase?.isNotEmpty() == true

    val editorOverlayState: CalendarEditorOverlayState?
        get() = if (showEditor) {
            CalendarEditorOverlayState(
                sessionKey = editorSessionKey,
                initialEvent = editingEvent,
                initialDate = editorInitialDate,
                initialStartMinutes = editorInitialStartMinutes
            )
        } else {
            null
        }

    fun clearAll() {
        overflowMenuExpanded = false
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
        dismissEditor()
        dismissPassphraseDialog()
    }

    fun openEditor(event: CalendarEvent?, date: LocalDate, startMinutes: Int?) {
        editorSessionKey += 1L
        editingEvent = event
        editorInitialDate = date
        editorInitialStartMinutes = startMinutes
        showEditor = true
    }

    fun dismissEditor() {
        showEditor = false
        editingEvent = null
    }

    fun requestVaultPassphrase(uri: Uri, mode: CalendarPassphraseDialogMode) {
        pendingVaultUri = uri
        passphraseDialogMode = mode
    }

    fun dismissPassphraseDialog() {
        passphraseDialogMode = null
        pendingVaultUri = null
        syncAfterPassphrase = false
    }

    fun wipeSyncPassphrase() {
        syncPassphrase?.fill('\u0000')
        syncPassphrase = null
    }

    fun triggerSyncNow(
        syncSetupState: SyncSetupUiState,
        viewModel: CalendarViewModel,
        onPickSafFolder: () -> Unit
    ) {
        if (syncSetupState.activeProvider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
            onPickSafFolder()
            return
        }
        val current = syncPassphrase
        if (current == null || current.isEmpty()) {
            syncAfterPassphrase = true
            passphraseDialogMode = CalendarPassphraseDialogMode.SYNC
            return
        }
        val syncCopy = current.copyOf()
        try {
            viewModel.syncNowWithSaf(syncCopy)
        } finally {
            syncCopy.fill('\u0000')
        }
    }

    fun confirmPassphrase(
        mode: CalendarPassphraseDialogMode,
        chars: CharArray,
        viewModel: CalendarViewModel
    ) {
        val targetUri = pendingVaultUri
        val shouldSyncNow = syncAfterPassphrase
        dismissPassphraseDialog()
        try {
            when (mode) {
                CalendarPassphraseDialogMode.EXPORT_VAULT -> {
                    if (targetUri != null) viewModel.exportVaultToUri(targetUri, chars)
                }

                CalendarPassphraseDialogMode.IMPORT_VAULT -> {
                    if (targetUri != null) viewModel.importVaultFromUri(targetUri, chars)
                }

                CalendarPassphraseDialogMode.SYNC -> {
                    wipeSyncPassphrase()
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

    companion object {
        fun saver(initialSelectedDate: LocalDate) = listSaver<CalendarNavOverlayController, Boolean>(
            save = { c ->
                listOf(
                    c.showYearHeatmap,
                    c.showDatePickerSheet,
                    c.showQuickEntrySheet,
                    c.showFreeSlotFinderSheet,
                    c.showCalendarManagerSheet,
                    c.showVaultBackupDialog,
                    c.showCloudSync,
                    c.showAuditLog,
                    c.showHelpGuide,
                    c.showAboutSheet
                )
            },
            restore = { saved ->
                CalendarNavOverlayController(initialSelectedDate).apply {
                    showYearHeatmap = saved.getOrElse(0) { false }
                    showDatePickerSheet = saved.getOrElse(1) { false }
                    showQuickEntrySheet = saved.getOrElse(2) { false }
                    showFreeSlotFinderSheet = saved.getOrElse(3) { false }
                    showCalendarManagerSheet = saved.getOrElse(4) { false }
                    showVaultBackupDialog = saved.getOrElse(5) { false }
                    showCloudSync = saved.getOrElse(6) { false }
                    showAuditLog = saved.getOrElse(7) { false }
                    showHelpGuide = saved.getOrElse(8) { false }
                    showAboutSheet = saved.getOrElse(9) { false }
                }
            }
        )
    }
}

@Composable
internal fun rememberCalendarNavOverlayController(
    initialSelectedDate: LocalDate
): CalendarNavOverlayController = rememberSaveable(
    saver = CalendarNavOverlayController.saver(initialSelectedDate)
) {
    CalendarNavOverlayController(initialSelectedDate)
}
