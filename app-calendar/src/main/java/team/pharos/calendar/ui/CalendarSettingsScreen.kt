package team.pharos.calendar.ui

import android.content.Context
import android.os.Build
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.concurrent.atomic.AtomicBoolean
import team.pharos.calendar.R
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosSupportBanner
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

private const val SUPPORT_DOMAIN_FALLBACK = "app.lava.top"
private const val SUPPORT_PREFS_NAME = "pharos_calendar_support_prefs"
private const val KEY_SUPPORT_FIRST_LAUNCH_MS = "first_launch_ms"
private const val KEY_SUPPORT_LAUNCH_COUNT = "launch_count"
private const val KEY_SUPPORT_DISMISSED_FOREVER = "dismissed_forever"
private const val KEY_SUPPORT_LATER_UNTIL_MS = "later_until_ms"
private const val SUPPORT_MIN_LAUNCHES = 5
private const val SUPPORT_COOLDOWN_MS = 30L * 24L * 60L * 60L * 1000L

private object CalendarSupportBannerGate {
    private val sessionLaunchRecorded = AtomicBoolean(false)

    fun evaluateAndRecordSession(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        val storedFirstLaunch = prefs.getLong(KEY_SUPPORT_FIRST_LAUNCH_MS, 0L)
        val firstLaunch = if (storedFirstLaunch > 0L) storedFirstLaunch else nowMs
        val currentLaunches = prefs.getInt(KEY_SUPPORT_LAUNCH_COUNT, 0)
        val launchCount = if (sessionLaunchRecorded.compareAndSet(false, true)) {
            val incremented = currentLaunches + 1
            prefs.edit {
                if (storedFirstLaunch <= 0L) {
                    putLong(KEY_SUPPORT_FIRST_LAUNCH_MS, firstLaunch)
                }
                putInt(KEY_SUPPORT_LAUNCH_COUNT, incremented)
            }
            incremented
        } else {
            if (storedFirstLaunch <= 0L) {
                prefs.edit { putLong(KEY_SUPPORT_FIRST_LAUNCH_MS, firstLaunch) }
            }
            currentLaunches
        }
        val dismissedForever = prefs.getBoolean(KEY_SUPPORT_DISMISSED_FOREVER, false)
        val laterUntil = prefs.getLong(KEY_SUPPORT_LATER_UNTIL_MS, 0L)
        val elapsed = (nowMs - firstLaunch).coerceAtLeast(0L)
        return !dismissedForever &&
            launchCount >= SUPPORT_MIN_LAUNCHES &&
            elapsed >= SUPPORT_COOLDOWN_MS &&
            nowMs >= laterUntil
    }

    fun deferPrompt(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putLong(KEY_SUPPORT_LATER_UNTIL_MS, nowMs + SUPPORT_COOLDOWN_MS) }
    }

    fun dismissForever(context: Context) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putBoolean(KEY_SUPPORT_DISMISSED_FOREVER, true) }
    }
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showSupportBanner by remember(context) {
        mutableStateOf(CalendarSupportBannerGate.evaluateAndRecordSession(context))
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
        AppearanceSection(
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            dynamicColor = dynamicColor,
            onDynamicColorChange = onDynamicColorChange,
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = onHapticsEnabledChange
        )

        CalendarPreferencesSection(
            preferences = preferences,
            onPreferencesChange = onPreferencesChange
        )

        CalendarsAndDataSection(
            calendarsCount = calendarsCount,
            eventsCount = eventsCount,
            onOpenCalendarManager = onOpenCalendarManager,
            onImportIcs = onImportIcs,
            onExportIcs = onExportIcs
        )

        PrivacyAndBackupSection(
            isOfflineFlavor = isOfflineFlavor,
            onOpenVaultBackup = onOpenVaultBackup,
            onOpenCloudSync = onOpenCloudSync,
            onOpenAuditLog = onOpenAuditLog
        )

        if (showSupportBanner) {
            PharosSupportBanner(
                title = stringResource(R.string.cal_settings_support_banner_title),
                body = stringResource(R.string.cal_settings_support_banner_body),
                ctaLabel = stringResource(R.string.cal_settings_support_banner_cta),
                dismissLabel = stringResource(R.string.cal_settings_support_banner_dismiss_forever),
                laterLabel = stringResource(R.string.cal_settings_support_banner_later),
                onSupport = onOpenDonation,
                onDismissForever = {
                    CalendarSupportBannerGate.dismissForever(context)
                    showSupportBanner = false
                },
                onLater = {
                    CalendarSupportBannerGate.deferPrompt(context)
                    showSupportBanner = false
                }
            )
        }

        SupportAndAboutSection(
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenDonation = onOpenDonation,
            onOpenAbout = onOpenAbout
        )
    }
}

@Composable
private fun AppearanceSection(
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit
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
private fun CalendarPreferencesSection(
    preferences: CalendarPreferences,
    onPreferencesChange: (CalendarPreferences) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.settings_calendar_section)) {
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
private fun CalendarsAndDataSection(
    calendarsCount: Int,
    eventsCount: Int,
    onOpenCalendarManager: () -> Unit,
    onImportIcs: () -> Unit,
    onExportIcs: () -> Unit
) {
    val safeCalendarsCount = calendarsCount.coerceAtLeast(0)
    val safeEventsCount = eventsCount.coerceAtLeast(0)
    val eventsLabel = pluralStringResource(R.plurals.events_count, safeEventsCount, safeEventsCount)

    PharosGroupedSection(title = stringResource(R.string.cal_settings_data_section)) {
        PharosListRow(
            title = stringResource(R.string.cal_settings_manage_calendars),
            subtitle = stringResource(R.string.cal_settings_manage_calendars_desc, safeCalendarsCount),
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
private fun PrivacyAndBackupSection(
    isOfflineFlavor: Boolean,
    onOpenVaultBackup: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    val cloudSyncSubtitle = if (isOfflineFlavor) {
        stringResource(R.string.cal_settings_cloud_sync_offline_desc)
    } else {
        stringResource(R.string.cal_settings_cloud_sync_desc)
    }

    PharosGroupedSection(title = stringResource(R.string.cal_settings_privacy_section)) {
        PharosListRow(
            title = stringResource(R.string.cal_settings_vault_backup),
            subtitle = stringResource(R.string.cal_settings_vault_backup_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultBackup
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.cal_settings_cloud_sync),
            subtitle = cloudSyncSubtitle,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.cal_settings_audit_log),
            subtitle = stringResource(R.string.cal_settings_audit_log_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenAuditLog
        )
    }
}

@Composable
private fun SupportAndAboutSection(
    editionLabel: String,
    versionName: String,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val supportHost = remember {
        SupportLinks.DONATION_URL
            .toUri()
            .host
            ?.takeIf(String::isNotBlank)
            ?: SUPPORT_DOMAIN_FALLBACK
    }

    PharosGroupedSection(title = stringResource(R.string.cal_settings_support_section)) {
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
            title = stringResource(R.string.settings_edition_row),
            meta = editionLabel
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_version_row),
            meta = versionName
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
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}
