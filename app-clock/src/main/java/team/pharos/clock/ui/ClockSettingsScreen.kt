package team.pharos.clock.ui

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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.net.URI
import java.util.Locale
import team.pharos.clock.R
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

internal const val CLOCK_SETTINGS_LARGE_FONT_SCALE: Float = 1.3f
internal val CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES: List<Int> = listOf(5, 10, 15, 20)
internal val CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS: List<Int> = listOf(0, 15, 30, 60)

private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"
private const val SUPPORT_DOMAIN_PREFIX = "app."

internal fun clockSettingsIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun clockSettingsNormalizeSnoozeMinutes(minutes: Int): Int =
    minutes.coerceIn(CLOCK_VM_MIN_SNOOZE_MINUTES, CLOCK_VM_MAX_SNOOZE_MINUTES)

internal fun clockSettingsNormalizeGradualVolumeSeconds(seconds: Int): Int =
    seconds.coerceIn(CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS, CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS)

internal fun clockSettingsSnoozeOptions(selectedMinutes: Int): List<Int> {
    val normalized = clockSettingsNormalizeSnoozeMinutes(selectedMinutes)
    return if (normalized in CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES) CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES
    else (CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES + normalized).sorted()
}

internal fun clockSettingsGradualVolumeOptions(selectedSeconds: Int): List<Int> {
    val normalized = clockSettingsNormalizeGradualVolumeSeconds(selectedSeconds)
    return if (normalized in CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS) CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS
    else (CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS + normalized).sorted()
}

internal fun clockSettingsSupportHost(url: String = SupportLinks.DONATION_URL): String =
    runCatching { URI(url.trim()).host }
        .getOrNull()
        ?.let { host ->
            if (host.startsWith(SUPPORT_DOMAIN_PREFIX, ignoreCase = true)) host.drop(SUPPORT_DOMAIN_PREFIX.length)
            else host
        }
        ?.takeIf(String::isNotBlank)
        ?: SUPPORT_DOMAIN_FALLBACK

internal fun clockSettingsShortEditionLabel(editionLabel: String): String {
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

internal fun clockSettingsBuildMeta(versionName: String, editionLabel: String): String {
    val cleanVersion = versionName.trim()
    val cleanEdition = clockSettingsShortEditionLabel(editionLabel)
    return when {
        cleanVersion.isNotEmpty() && cleanEdition.isNotEmpty() -> "$cleanVersion · $cleanEdition"
        cleanVersion.isNotEmpty() -> cleanVersion
        else -> cleanEdition
    }
}

internal fun clockSettingsThemeSelectorColumns(fontScale: Float): Int =
    if (fontScale.isFinite() && fontScale >= CLOCK_SETTINGS_LARGE_FONT_SCALE) 2 else 4

internal fun clockSettingsShouldShowPermissionsSection(
    hasNotificationPermission: Boolean,
    canScheduleExactAlarms: Boolean
): Boolean = !hasNotificationPermission || !canScheduleExactAlarms

@Composable
private fun resolveIsRussian(): Boolean {
    val configuration = LocalConfiguration.current
    val locale = if (configuration.locales.isEmpty) {
        Locale.getDefault()
    } else {
        configuration.locales[0] ?: Locale.getDefault()
    }
    return clockSettingsIsRussianLocale(locale)
}

private fun settingsText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en

@Composable
fun ClockSettingsScreen(
    editionLabel: String,
    versionName: String,
    isOfflineFlavor: Boolean,
    alarmsCount: Int,
    defaultSnoozeMinutes: Int,
    onDefaultSnoozeChange: (Int) -> Unit,
    defaultGradualVolumeSeconds: Int,
    onDefaultGradualVolumeChange: (Int) -> Unit,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenCloudSync: () -> Unit,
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
    onScreenProtectionChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPharosHaptics()
    val isRu = resolveIsRussian()

    var hasNotificationPermission by remember(context) {
        mutableStateOf(hasClockNotificationPermission(context))
    }
    var canScheduleExactAlarms by remember(context) {
        mutableStateOf(hasClockExactAlarmPermission(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = hasClockNotificationPermission(context)
                canScheduleExactAlarms = hasClockExactAlarmPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        // (1) Appearance
        AppearanceSection(
            isRu = isRu,
            themeMode = themeMode,
            onThemeModeChange = { haptics.tick(); onThemeModeChange(it) },
            dynamicColor = dynamicColor,
            onDynamicColorChange = { haptics.tick(); onDynamicColorChange(it) },
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = { haptics.tick(); onHapticsEnabledChange(it) }
        )

        // (2) Alarms, timers & clock settings
        AlarmsDefaultsSection(
            isRu = isRu,
            alarmsCount = alarmsCount,
            defaultSnoozeMinutes = defaultSnoozeMinutes,
            onDefaultSnoozeChange = { haptics.tick(); onDefaultSnoozeChange(it) },
            defaultGradualVolumeSeconds = defaultGradualVolumeSeconds,
            onDefaultGradualVolumeChange = { haptics.tick(); onDefaultGradualVolumeChange(it) }
        )

        if (clockSettingsShouldShowPermissionsSection(hasNotificationPermission, canScheduleExactAlarms)) {
            PermissionsSection(
                isRu = isRu,
                hasNotificationPermission = hasNotificationPermission,
                canScheduleExactAlarms = canScheduleExactAlarms,
                onOpenNotificationSettings = {
                    haptics.tick()
                    openClockNotificationSettings(context, unavailableMessage = "", onShowMessage = {})
                },
                onOpenExactAlarmSettings = {
                    haptics.tick()
                    openClockExactAlarmSettings(context, unavailableMessage = "") {
                        openAppDetailsSettingsFallback(context)
                    }
                }
            )
        }

        // (3) Privacy & data + Updates
        PrivacyAndDataSection(
            isRu = isRu,
            isOfflineFlavor = isOfflineFlavor,
            onOpenVaultBackup = { haptics.tick(); onOpenVaultBackup() },
            onOpenCloudSync = { haptics.tick(); onOpenCloudSync() },
            onOpenAuditLog = { haptics.tick(); onOpenAuditLog() },
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange
        )

        PharosUpdatesSettingsSection(
            isOfflineEdition = isOfflineFlavor,
            intervalDays = updateIntervalDays,
            lastCheckedMillis = updateLastCheckedMillis,
            isChecking = isCheckingUpdate,
            statusMessage = updateStatusMessage,
            onIntervalChange = { haptics.tick(); onUpdateIntervalChange(it) },
            onCheckNow = { haptics.tick(); onCheckUpdateNow() },
            onOpenReleasesPage = { haptics.tick(); onOpenReleasesPage() }
        )

        // (4) Support & about
        ProjectAndSupportSection(
            isRu = isRu,
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenHelpGuide = { haptics.tick(); onOpenHelpGuide() },
            onOpenDonation = { haptics.tick(); onOpenDonation() },
            onOpenAbout = { haptics.tick(); onOpenAbout() }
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
                text = stringResource(R.string.clock_settings_theme_label),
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
                title = stringResource(R.string.clock_settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.clock_settings_haptics),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun AlarmsDefaultsSection(
    isRu: Boolean,
    alarmsCount: Int,
    defaultSnoozeMinutes: Int,
    onDefaultSnoozeChange: (Int) -> Unit,
    defaultGradualVolumeSeconds: Int,
    onDefaultGradualVolumeChange: (Int) -> Unit
) {
    val safeAlarmsCount = alarmsCount.coerceAtLeast(0)
    val normalizedSnoozeMinutes = clockSettingsNormalizeSnoozeMinutes(defaultSnoozeMinutes)
    val snoozeOptions = remember(normalizedSnoozeMinutes) {
        clockSettingsSnoozeOptions(normalizedSnoozeMinutes)
    }
    val normalizedGradualSeconds = clockSettingsNormalizeGradualVolumeSeconds(defaultGradualVolumeSeconds)
    val gradualVolumeOptions = remember(normalizedGradualSeconds) {
        clockSettingsGradualVolumeOptions(normalizedGradualSeconds)
    }

    PharosGroupedSection(title = settingsText(isRu, "Будильники и часы", "Alarms & clock")) {
        PharosListRow(
            title = stringResource(R.string.clock_settings_alarms_count),
            meta = safeAlarmsCount.toString(),
            subtitleMaxLines = 6
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        DropdownPreferenceRow(
            title = stringResource(R.string.clock_settings_default_snooze),
            selectedValue = normalizedSnoozeMinutes,
            options = snoozeOptions,
            optionLabel = { minutes ->
                stringResource(R.string.clock_settings_minutes_short, minutes)
            },
            onSelect = onDefaultSnoozeChange
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        DropdownPreferenceRow(
            title = stringResource(R.string.clock_settings_gradual_volume),
            subtitle = stringResource(R.string.clock_settings_gradual_volume_desc),
            selectedValue = normalizedGradualSeconds,
            options = gradualVolumeOptions,
            optionLabel = { seconds ->
                if (seconds <= 0) {
                    stringResource(R.string.clock_settings_gradual_volume_off)
                } else {
                    stringResource(R.string.clock_settings_seconds_short, seconds)
                }
            },
            onSelect = onDefaultGradualVolumeChange
        )
    }
}

@Composable
private fun PermissionsSection(
    isRu: Boolean,
    hasNotificationPermission: Boolean,
    canScheduleExactAlarms: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit
) {
    val showNotifications = !hasNotificationPermission
    val showExactAlarms = !canScheduleExactAlarms
    if (!showNotifications && !showExactAlarms) return

    PharosGroupedSection(title = settingsText(isRu, "Разрешения", "Permissions")) {
        if (showNotifications) {
            PharosListRow(
                title = settingsText(isRu, "Уведомления отключены", "Notifications turned off"),
                subtitle = settingsText(
                    isRu,
                    "Разрешите уведомления, чтобы сигналы будильников и таймеров отображались вовремя.",
                    "Allow notifications so alarm and timer alerts appear reliably."
                ),
                subtitleMaxLines = 6,
                meta = stringResource(R.string.clock_exact_alarm_banner_action),
                trailing = { RowChevronIcon() },
                onClick = onOpenNotificationSettings
            )
        }
        if (showNotifications && showExactAlarms) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
        }
        if (showExactAlarms) {
            PharosListRow(
                title = stringResource(R.string.clock_exact_alarm_banner_title),
                subtitle = stringResource(R.string.clock_exact_alarm_banner_body),
                subtitleMaxLines = 6,
                meta = stringResource(R.string.clock_exact_alarm_banner_action),
                trailing = { RowChevronIcon() },
                onClick = onOpenExactAlarmSettings
            )
        }
    }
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
            "Локальная папка (облако отключено в офлайн-версии)",
            "Local folder only (cloud off in Offline edition)"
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
            title = stringResource(R.string.clock_settings_vault_backup),
            subtitle = stringResource(R.string.clock_settings_vault_backup_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultBackup
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Синхронизация и папка", "Sync & folder"),
            subtitle = syncSubtitle,
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Журнал сети", "Network log"),
            subtitle = settingsText(
                isRu,
                "Без телеметрии. Локальная проверка запросов.",
                "Zero telemetry. Review outbound requests locally."
            ),
            subtitleMaxLines = 6,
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
    val supportHost = remember { clockSettingsSupportHost() }

    PharosGroupedSection(
        title = settingsText(isRu, "Поддержка и о приложении", "Support & about")
    ) {
        PharosListRow(
            title = settingsText(isRu, "Справка и руководство", "Help & guide"),
            subtitle = settingsText(
                isRu,
                "Будильники, мировое время, таймеры, секундомер и приватность",
                "Alarms, world clock, timers, stopwatch, and privacy"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.clock_settings_support),
            subtitle = stringResource(R.string.clock_settings_support_desc),
            subtitleMaxLines = 6,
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
            title = stringResource(R.string.clock_settings_about),
            subtitle = stringResource(R.string.clock_settings_about_license_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Сборка", "Build"),
            subtitleMaxLines = 6,
            meta = clockSettingsBuildMeta(versionName, editionLabel)
        )
    }
}

@Composable
private fun DropdownPreferenceRow(
    title: String,
    selectedValue: Int,
    options: List<Int>,
    optionLabel: @Composable (Int) -> String,
    onSelect: (Int) -> Unit,
    subtitle: String? = null
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = title,
            subtitle = subtitle,
            subtitleMaxLines = 6,
            meta = optionLabel(selectedValue),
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
            options.forEach { option ->
                val isSelected = option == selectedValue
                DropdownMenuItem(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    text = {
                        Text(
                            text = optionLabel(option),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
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
                    } else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    PharosListRow(
        title = title,
        subtitle = subtitle,
        subtitleMaxLines = 6,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null
            )
        },
        modifier = Modifier
            .heightIn(min = PharosSpacing.minTouchTarget)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
    )
}

@Composable
private fun ThemeModeSegmentedSelector(
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val systemLabel = stringResource(R.string.clock_settings_theme_system)
    val lightLabel = stringResource(R.string.clock_settings_theme_light)
    val darkLabel = stringResource(R.string.clock_settings_theme_dark)
    val amoledLabel = stringResource(R.string.clock_settings_theme_amoled)
    val options = remember(systemLabel, lightLabel, darkLabel, amoledLabel) {
        listOf(
            PharosThemeMode.SYSTEM to systemLabel,
            PharosThemeMode.LIGHT to lightLabel,
            PharosThemeMode.DARK to darkLabel,
            PharosThemeMode.AMOLED to amoledLabel
        )
    }
    val columns = clockSettingsThemeSelectorColumns(LocalDensity.current.fontScale)
    val rows = remember(options, columns) { options.chunked(columns) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(SegmentedTrackPadding),
        verticalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        rows.forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
            ) {
                rowOptions.forEach { (mode, label) ->
                    val isSelected = mode == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent)
                            .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(mode) })
                            .padding(horizontal = PharosSpacing.xxs, vertical = SegmentedItemVerticalPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun openAppDetailsSettingsFallback(context: Context) {
    val detailsIntent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    )
    try {
        context.startActivity(detailsIntent)
    } catch (_: ActivityNotFoundException) {
        // Device does not expose an app details settings screen.
    } catch (_: SecurityException) {
        // System restricted opening app details settings.
    }
}

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}
