package team.pharos.calendar.ui

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import team.pharos.calendar.R
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosScreenProtectionRow
import team.pharos.design.components.PharosUpdatesSettingsSection
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp

private const val REMINDER_NONE = -1
private const val REMINDER_AT_START = 0
private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 1440
private val DEFAULT_REMINDER_OPTIONS: List<Int> = listOf(
    REMINDER_NONE,
    REMINDER_AT_START,
    5,
    10,
    15,
    30,
    MINUTES_PER_HOUR,
    MINUTES_PER_DAY
)

private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"
private const val SUPPORT_DOMAIN_PREFIX = "app."

@Composable
private fun rememberIsRussian(): Boolean {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
}

private fun settingsText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en

private fun shortEditionLabel(editionLabel: String): String {
    val trimmed = editionLabel.trim()
    val suffix = when {
        trimmed.endsWith(" версия", ignoreCase = true) -> " версия"
        trimmed.endsWith("-версия", ignoreCase = true) -> "-версия"
        trimmed.endsWith(" edition", ignoreCase = true) -> " edition"
        else -> null
    }
    return suffix
        ?.let { trimmed.dropLast(it.length).trim() }
        ?.takeIf(String::isNotEmpty)
        ?: trimmed
}

@Composable
fun CalendarSettingsScreen(
    editionLabel: String,
    versionName: String,
    isOfflineFlavor: Boolean,
    preferences: CalendarPreferences,
    onPreferencesChange: (CalendarPreferences) -> Unit,
    calendarsCount: Int,
    eventsCount: Int,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenCalendarManager: () -> Unit,
    onImportIcs: () -> Unit,
    onExportIcs: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenHelpGuide: () -> Unit = {},
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPharosHaptics()
    val isRu = rememberIsRussian()
    val exactAlarmSettingsUnavailableMsg = stringResource(R.string.cal_settings_exact_alarm_settings_unavailable)

    var canScheduleExactAlarms by remember(context) {
        mutableStateOf(canScheduleExactAlarmsCompat(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canScheduleExactAlarms = canScheduleExactAlarmsCompat(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        // (1) Appearance
        AppearanceSection(
            isRu = isRu,
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                haptics.tick()
                onThemeModeChange(mode)
            },
            dynamicColor = dynamicColor,
            onDynamicColorChange = { enabled ->
                haptics.tick()
                onDynamicColorChange(enabled)
            },
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = { enabled ->
                haptics.tick()
                onHapticsEnabledChange(enabled)
            }
        )

        // (2) Calendar display, reminders, calendars & ICS
        CalendarAndDataSection(
            isRu = isRu,
            preferences = preferences,
            onPreferencesChange = { next ->
                haptics.tick()
                onPreferencesChange(next)
            },
            calendarsCount = calendarsCount,
            eventsCount = eventsCount,
            onOpenCalendarManager = {
                haptics.tick()
                onOpenCalendarManager()
            },
            onImportIcs = {
                haptics.tick()
                onImportIcs()
            },
            onExportIcs = {
                haptics.tick()
                onExportIcs()
            }
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExactAlarms) {
            NotificationsExactAlarmSection(
                onAllowClick = {
                    haptics.tick()
                    openExactAlarmSettings(
                        context = context,
                        unavailableMessage = exactAlarmSettingsUnavailableMsg,
                        onShowMessage = onShowMessage
                    )
                }
            )
        }

        // (3) Privacy & data + Updates
        PrivacyAndDataSection(
            isRu = isRu,
            isOfflineFlavor = isOfflineFlavor,
            onOpenVaultBackup = {
                haptics.tick()
                onOpenVaultBackup()
            },
            onOpenCloudSync = {
                haptics.tick()
                onOpenCloudSync()
            },
            onOpenAuditLog = {
                haptics.tick()
                onOpenAuditLog()
            },
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange
        )

        PharosUpdatesSettingsSection(
            isOfflineEdition = isOfflineFlavor,
            intervalDays = updateIntervalDays,
            lastCheckedMillis = updateLastCheckedMillis,
            isChecking = isCheckingUpdate,
            statusMessage = updateStatusMessage,
            onIntervalChange = { days ->
                haptics.tick()
                onUpdateIntervalChange(days)
            },
            onCheckNow = {
                haptics.tick()
                onCheckUpdateNow()
            },
            onOpenReleasesPage = {
                haptics.tick()
                onOpenReleasesPage()
            }
        )

        // (4) Support & about
        ProjectAndSupportSection(
            isRu = isRu,
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenHelpGuide = {
                haptics.tick()
                onOpenHelpGuide()
            },
            onOpenDonation = {
                haptics.tick()
                onOpenDonation()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            }
        )
    }
}

@Composable
private fun AppearanceSection(
    isRu: Boolean,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit
) {
    PharosGroupedSection(title = settingsText(isRu, "Оформление", "Appearance")) {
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
            ThemeModeSegmentedSelector(
                selected = themeMode,
                onSelect = onThemeModeChange
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SettingsToggleRow(
                title = stringResource(R.string.settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.settings_haptics),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun CalendarAndDataSection(
    isRu: Boolean,
    preferences: CalendarPreferences,
    onPreferencesChange: (CalendarPreferences) -> Unit,
    calendarsCount: Int,
    eventsCount: Int,
    onOpenCalendarManager: () -> Unit,
    onImportIcs: () -> Unit,
    onExportIcs: () -> Unit
) {
    val safeCalendarsCount = calendarsCount.coerceAtLeast(0)
    val safeEventsCount = eventsCount.coerceAtLeast(0)
    val eventsLabel = pluralStringResource(R.plurals.events_count, safeEventsCount, safeEventsCount)

    PharosGroupedSection(title = settingsText(isRu, "Календарь и данные", "Calendar & data")) {
        SettingsToggleRow(
            title = stringResource(R.string.settings_start_monday),
            checked = preferences.startOnMonday,
            onCheckedChange = { checked ->
                onPreferencesChange(preferences.copy(startOnMonday = checked))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.settings_show_week_numbers),
            checked = preferences.showWeekNumbers,
            onCheckedChange = { checked ->
                onPreferencesChange(preferences.copy(showWeekNumbers = checked))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.cal_settings_highlight_weekends),
            checked = preferences.highlightWeekends,
            onCheckedChange = { checked ->
                onPreferencesChange(preferences.copy(highlightWeekends = checked))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.settings_show_birthdays),
            checked = preferences.showBirthdays,
            onCheckedChange = { checked ->
                onPreferencesChange(preferences.copy(showBirthdays = checked))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.cal_settings_show_system_calendars),
            checked = preferences.showSystemCalendars,
            onCheckedChange = { checked ->
                onPreferencesChange(preferences.copy(showSystemCalendars = checked))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        DefaultReminderRow(
            selectedMinutes = preferences.defaultReminderMinutes,
            onSelectMinutes = { minutes ->
                onPreferencesChange(preferences.copy(defaultReminderMinutes = minutes))
            }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.cal_settings_manage_calendars),
            subtitle = settingsText(
                isRu,
                "Локальные календари, цвета, календарь по умолчанию ($safeCalendarsCount)",
                "Local calendars, colors, and default calendar ($safeCalendarsCount)"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenCalendarManager
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.cal_settings_import_ics),
            subtitle = stringResource(R.string.cal_settings_import_ics_desc),
            trailing = { RowChevronIcon() },
            onClick = onImportIcs
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.cal_settings_export_ics),
            subtitle = stringResource(R.string.cal_settings_export_ics_desc, eventsLabel),
            trailing = { RowChevronIcon() },
            onClick = onExportIcs
        )
    }
}

@Composable
private fun DefaultReminderRow(
    selectedMinutes: Int,
    onSelectMinutes: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val normalizedSelected = if (selectedMinutes < REMINDER_AT_START) REMINDER_NONE else selectedMinutes

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = stringResource(R.string.cal_settings_default_reminder),
            meta = formatReminderOptionLabel(normalizedSelected),
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(TrailingIconSize)
                )
            },
            onClick = { expanded = true }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DEFAULT_REMINDER_OPTIONS.forEach { minutes ->
                val isSelected = minutes == normalizedSelected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = formatReminderOptionLabel(minutes),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(ExternalIconSize)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectMinutes(minutes)
                    }
                )
            }
        }
    }
}

@Composable
private fun formatReminderOptionLabel(minutes: Int): String = when {
    minutes < REMINDER_AT_START -> stringResource(R.string.event_detail_reminder_none)
    minutes == REMINDER_AT_START -> stringResource(R.string.event_detail_reminder_at_start)
    minutes % MINUTES_PER_DAY == 0 -> stringResource(
        R.string.cal_settings_reminder_days_short,
        minutes / MINUTES_PER_DAY
    )
    minutes % MINUTES_PER_HOUR == 0 -> stringResource(
        R.string.cal_settings_reminder_hours_short,
        minutes / MINUTES_PER_HOUR
    )
    else -> stringResource(R.string.cal_settings_reminder_minutes_short, minutes)
}

@Composable
private fun PrivacyAndDataSection(
    isRu: Boolean,
    isOfflineFlavor: Boolean,
    onOpenVaultBackup: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit
) {
    val syncSubtitle = if (isOfflineFlavor) {
        settingsText(
            isRu,
            "Локальная папка на устройстве (облако отключено в офлайн-версии)",
            "Local folder on this device (cloud disabled in Offline edition)"
        )
    } else {
        settingsText(
            isRu,
            "Зашифрованная копия в выбранной папке или облаке",
            "Encrypted copy in a local folder or cloud storage"
        )
    }

    PharosGroupedSection(title = settingsText(isRu, "Приватность и данные", "Privacy & data")) {
        PharosListRow(
            title = stringResource(R.string.cal_settings_vault_backup),
            subtitle = stringResource(R.string.cal_settings_vault_backup_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultBackup
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Синхронизация и папка", "Sync & folder"),
            subtitle = syncSubtitle,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Журнал сети", "Network log"),
            subtitle = settingsText(
                isRu,
                "Без телеметрии. Проверка исходящих запросов локально.",
                "Zero telemetry. Review outbound requests locally."
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenAuditLog
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosScreenProtectionRow(
            enabled = screenProtectionEnabled,
            onCheckedChange = onScreenProtectionChange
        )
    }
}

@Composable
private fun ProjectAndSupportSection(
    isRu: Boolean,
    editionLabel: String,
    versionName: String,
    onOpenHelpGuide: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val supportHost = remember {
        SupportLinks.DONATION_URL
            .toUri()
            .host
            ?.removePrefix(SUPPORT_DOMAIN_PREFIX)
            ?.takeIf(String::isNotBlank)
            ?: SUPPORT_DOMAIN_FALLBACK
    }

    PharosGroupedSection(
        title = settingsText(isRu, "Поддержка и о приложении", "Support & about")
    ) {
        PharosListRow(
            title = settingsText(isRu, "Справка и руководство", "Help & guide"),
            subtitle = settingsText(
                isRu,
                "Быстрый ввод, повторения, напоминания, .ics и приватность",
                "Quick Entry, recurrence, reminders, .ics, and privacy"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_support_link),
            subtitle = stringResource(R.string.cal_settings_support_desc),
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ExternalIconSize)
                )
            },
            onClick = onOpenDonation
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_about_support),
            subtitle = stringResource(R.string.cal_settings_about_license_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Сборка", "Build"),
            meta = "$versionName · ${shortEditionLabel(editionLabel)}"
        )
    }
}

@Composable
private fun SettingsToggleRow(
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
private fun ThemeModeSegmentedSelector(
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
            .padding(SegmentedTrackPadding),
        horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        options.forEach { (mode, label) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) }
                    )
                    .padding(
                        horizontal = PharosSpacing.xxs,
                        vertical = SegmentedItemVerticalPadding
                    ),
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
private fun NotificationsExactAlarmSection(
    onAllowClick: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.cal_settings_notifications_section)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(TrailingIconSize)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cal_settings_exact_alarm_title),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.cal_settings_exact_alarm_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(
                onClick = onAllowClick,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.cal_settings_exact_alarm_action),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun canScheduleExactAlarmsCompat(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        ?: return false
    return alarmManager.canScheduleExactAlarms()
}

private fun openExactAlarmSettings(
    context: Context,
    unavailableMessage: String,
    onShowMessage: (String) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onShowMessage(unavailableMessage)
    } catch (_: SecurityException) {
        onShowMessage(unavailableMessage)
    }
}

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}
