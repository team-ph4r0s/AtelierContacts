package team.pharos.suite.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import java.net.URI
import java.util.Locale
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.BuildConfig
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.sync.update.UpdateCheckInterval

internal val SuiteSettingsTrailingIconSize = 20.dp
internal val SuiteSettingsActionIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private val SegmentedItemHorizontalPadding = 4.dp

internal const val SUITE_SETTINGS_LARGE_FONT_SCALE: Float = 1.3f
private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"
private const val SUPPORT_DOMAIN_PREFIX = "app."
private const val BYTES_PER_KIB = 1024.0
private const val BYTES_PER_MIB = BYTES_PER_KIB * 1024.0
private const val BYTES_PER_GIB = BYTES_PER_MIB * 1024.0

internal val SUITE_SETTINGS_UPDATE_INTERVAL_OPTIONS: List<UpdateCheckInterval> = listOf(
    UpdateCheckInterval.EVERY_7_DAYS,
    UpdateCheckInterval.EVERY_14_DAYS,
    UpdateCheckInterval.EVERY_21_DAYS,
    UpdateCheckInterval.EVERY_30_DAYS,
    UpdateCheckInterval.DISABLED
)

internal fun suiteSettingsIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun suiteSettingsResolveFormattingLocale(
    isRu: Boolean,
    defaultLocale: Locale = Locale.getDefault()
): Locale {
    val defaultIsRu = suiteSettingsIsRussianLocale(defaultLocale)
    return when {
        isRu == defaultIsRu -> defaultLocale
        isRu -> Locale.forLanguageTag("ru-RU")
        else -> Locale.US
    }
}

internal fun suiteSettingsText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en

internal fun suiteSettingsThemeSelectorColumns(fontScale: Float): Int =
    if (fontScale.isFinite() && fontScale >= SUITE_SETTINGS_LARGE_FONT_SCALE) 2 else 4

internal fun suiteSettingsIntervalLabel(
    interval: UpdateCheckInterval,
    isRu: Boolean = suiteSettingsIsRussianLocale()
): String = when (interval) {
    UpdateCheckInterval.EVERY_7_DAYS -> suiteSettingsText(isRu, "Раз в 7 дней", "Every 7 days")
    UpdateCheckInterval.EVERY_14_DAYS -> suiteSettingsText(isRu, "Раз в 14 дней", "Every 14 days")
    UpdateCheckInterval.EVERY_21_DAYS -> suiteSettingsText(isRu, "Раз в 21 день", "Every 21 days")
    UpdateCheckInterval.EVERY_30_DAYS -> suiteSettingsText(isRu, "Раз в 30 дней", "Every 30 days")
    UpdateCheckInterval.DISABLED -> suiteSettingsText(isRu, "Выключено", "Off")
}

internal fun suiteSettingsEditionLabel(
    edition: AppEdition,
    isRu: Boolean = suiteSettingsIsRussianLocale()
): String = when (edition) {
    AppEdition.OFFLINE -> suiteSettingsText(isRu, "Офлайн", "Offline")
    AppEdition.STANDARD -> suiteSettingsText(isRu, "Стандарт", "Standard")
}

internal fun suiteSettingsSupportHost(url: String = SupportLinks.DONATION_URL): String =
    runCatching { URI(url.trim()).host }
        .getOrNull()
        ?.let { host ->
            if (host.startsWith(SUPPORT_DOMAIN_PREFIX, ignoreCase = true)) {
                host.drop(SUPPORT_DOMAIN_PREFIX.length)
            } else {
                host
            }
        }
        ?.takeIf(String::isNotBlank)
        ?: SUPPORT_DOMAIN_FALLBACK

internal fun suiteSettingsBuildVersionMeta(
    versionName: String,
    editionLabel: String
): String {
    val cleanVersion = versionName.trim()
    val cleanEdition = editionLabel.trim()
    return when {
        cleanVersion.isNotEmpty() && cleanEdition.isNotEmpty() -> "$cleanVersion · $cleanEdition"
        cleanVersion.isNotEmpty() -> cleanVersion
        else -> cleanEdition
    }
}

internal fun suiteSettingsFormatByteSize(
    bytes: Long,
    locale: Locale = Locale.getDefault()
): String {
    val safe = bytes.coerceAtLeast(0L)
    val isRu = suiteSettingsIsRussianLocale(locale)
    return when {
        safe >= BYTES_PER_GIB -> String.format(locale, "%.2f %s", safe / BYTES_PER_GIB, if (isRu) "ГБ" else "GB")
        safe >= BYTES_PER_MIB -> String.format(locale, "%.1f %s", safe / BYTES_PER_MIB, if (isRu) "МБ" else "MB")
        safe >= BYTES_PER_KIB -> String.format(locale, "%.1f %s", safe / BYTES_PER_KIB, if (isRu) "КБ" else "KB")
        else -> "$safe ${if (isRu) "Б" else "B"}"
    }
}

@Composable
private fun resolveSettingsLocale(isRu: Boolean): Locale {
    val configuration = LocalConfiguration.current
    val configLocale = if (configuration.locales.isEmpty) {
        Locale.getDefault()
    } else {
        configuration.locales[0] ?: Locale.getDefault()
    }
    return suiteSettingsResolveFormattingLocale(isRu = isRu, defaultLocale = configLocale)
}

@Composable
fun SuiteSettingsScreen(
    uiState: SuiteUiState,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    isRu: Boolean,
    onDefaultEditionChange: (AppEdition) -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onRefreshAuditLog: () -> Unit,
    onClearAuditLog: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val context = LocalContext.current
    val formattingLocale = resolveSettingsLocale(isRu)
    var showClearAuditDialog by remember { mutableStateOf(false) }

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

        DownloadsAndUpdatesSection(
            isRu = isRu,
            formattingLocale = formattingLocale,
            uiState = uiState,
            onDefaultEditionChange = { edition ->
                haptics.tick()
                onDefaultEditionChange(edition)
            },
            onIntervalChange = { interval ->
                haptics.tick()
                onIntervalChange(interval)
            },
            onNotificationsChange = { enabled ->
                haptics.tick()
                onNotificationsChange(enabled)
            },
            onRequestInstallPermission = {
                haptics.tick()
                onRequestInstallPermission()
            },
            onClearCache = {
                haptics.tick()
                onClearCache()
            }
        )

        SuiteSecurityAndPrivacySection(
            isRu = isRu,
            formattingLocale = formattingLocale,
            context = context,
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange,
            auditEntries = uiState.auditEntries,
            onRefreshAuditLog = {
                haptics.tick()
                onRefreshAuditLog()
            },
            onRequestClearAuditLog = {
                haptics.tick()
                showClearAuditDialog = true
            }
        )

        SupportAndAboutSection(
            isRu = isRu,
            onOpenHelp = {
                haptics.tick()
                onOpenHelp()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            },
            onSupportClick = {
                haptics.tick()
                openExternalUrl(context, SupportLinks.DONATION_URL)
            }
        )
    }

    if (showClearAuditDialog) {
        SuiteClearAuditLogDialog(
            isRu = isRu,
            onDismiss = { showClearAuditDialog = false },
            onConfirm = {
                showClearAuditDialog = false
                haptics.tick()
                onClearAuditLog()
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
    PharosGroupedSection(title = suiteSettingsText(isRu, "Оформление", "Appearance")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = suiteSettingsText(isRu, "Тема", "Theme"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            ThemeModeSegmentedSelector(
                isRu = isRu,
                selected = themeMode,
                onSelect = onThemeModeChange
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SuiteSettingsToggleRow(
                title = suiteSettingsText(isRu, "Динамические цвета", "Dynamic color"),
                subtitle = suiteSettingsText(
                    isRu,
                    "Подстраивать оттенки под обои системы",
                    "Match system wallpaper palette"
                ),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SuiteSettingsToggleRow(
            title = suiteSettingsText(isRu, "Тактильный отклик", "Haptic feedback"),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun DownloadsAndUpdatesSection(
    isRu: Boolean,
    formattingLocale: Locale,
    uiState: SuiteUiState,
    onDefaultEditionChange: (AppEdition) -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onRequestInstallPermission: () -> Unit,
    onClearCache: () -> Unit
) {
    val formattedCacheSize = remember(uiState.cacheSizeBytes, formattingLocale) {
        suiteSettingsFormatByteSize(uiState.cacheSizeBytes, formattingLocale)
    }
    val hasCache = uiState.cacheSizeBytes > 0L

    PharosGroupedSection(title = suiteSettingsText(isRu, "Загрузки и обновления", "Downloads & updates")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = suiteSettingsText(isRu, "Редакция для новых установок", "Default edition"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = suiteSettingsText(
                    isRu,
                    "Офлайн-приложения без доступа в интернет продолжают обновляться через PharosSuite.",
                    "Offline apps without internet access still receive updates through PharosSuite."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
            EditionSegmentedSelector(
                isRu = isRu,
                selected = uiState.defaultEdition,
                onSelect = onDefaultEditionChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        IntervalDropdownRow(
            isRu = isRu,
            selectedInterval = uiState.updateInterval,
            onSelect = onIntervalChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SuiteSettingsToggleRow(
            title = suiteSettingsText(isRu, "Уведомления об обновлениях", "Update notifications"),
            subtitle = suiteSettingsText(
                isRu,
                "Сообщать, когда найдены проверенные обновления",
                "Notify when verified updates are available"
            ),
            checked = uiState.notificationsEnabled,
            onCheckedChange = onNotificationsChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SuiteInstallPermissionRow(
            isRu = isRu,
            granted = uiState.canInstallPackages,
            onClick = onRequestInstallPermission
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteSettingsText(isRu, "Кэш загрузок", "Download cache"),
            subtitle = if (hasCache) {
                suiteSettingsText(isRu, "Занято: $formattedCacheSize", "Using $formattedCacheSize")
            } else {
                suiteSettingsText(isRu, "Временные файлы отсутствуют", "No cached installer files")
            },
            subtitleMaxLines = 6,
            meta = if (hasCache) null else formattedCacheSize,
            trailing = if (hasCache) {
                {
                    TextButton(
                        onClick = onClearCache,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Text(
                            text = suiteSettingsText(isRu, "Очистить", "Clear"),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                null
            }
        )
    }
}

@Composable
private fun SupportAndAboutSection(
    isRu: Boolean,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onSupportClick: () -> Unit
) {
    val supportHost = remember { suiteSettingsSupportHost() }
    val currentEditionLabel = if (BuildConfig.FLAVOR.equals("offline", ignoreCase = true)) {
        stringResource(R.string.edition_offline)
    } else {
        stringResource(R.string.edition_standard)
    }
    val versionMeta = remember(currentEditionLabel) {
        suiteSettingsBuildVersionMeta(BuildConfig.VERSION_NAME, currentEditionLabel)
    }

    PharosGroupedSection(title = suiteSettingsText(isRu, "Поддержка и о приложении", "Support & about")) {
        PharosListRow(
            title = suiteSettingsText(isRu, "Справка и руководство", "Help & guide"),
            subtitle = suiteSettingsText(
                isRu,
                "Редакции, обновления офлайн-версий и проверка подлинности",
                "Editions, offline updates, and file verification"
            ),
            subtitleMaxLines = 6,
            trailing = { SuiteRowChevronIcon() },
            onClick = onOpenHelp
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteSettingsText(isRu, "Поддержать Pharos Team", "Support Pharos Team"),
            subtitle = suiteSettingsText(
                isRu,
                "Добровольно. Приложения остаются бесплатными.",
                "Voluntary. All apps remain free and open."
            ),
            subtitleMaxLines = 6,
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SuiteSettingsActionIconSize)
                )
            },
            onClick = onSupportClick
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteSettingsText(isRu, "О приложении и лицензия", "About & license"),
            subtitle = suiteSettingsText(
                isRu,
                "Исходный код, приватность и условия",
                "Source code, privacy, and license terms"
            ),
            subtitleMaxLines = 6,
            trailing = { SuiteRowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteSettingsText(isRu, "Версия", "Version"),
            subtitleMaxLines = 6,
            meta = versionMeta
        )
    }
}

@Composable
private fun IntervalDropdownRow(
    isRu: Boolean,
    selectedInterval: UpdateCheckInterval,
    onSelect: (UpdateCheckInterval) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = suiteSettingsText(isRu, "Интервал проверки", "Check interval"),
            subtitle = suiteSettingsText(
                isRu,
                "Фоновая проверка новых релизов",
                "Background release checks"
            ),
            subtitleMaxLines = 6,
            meta = suiteSettingsIntervalLabel(selectedInterval, isRu),
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(SuiteSettingsTrailingIconSize)
                )
            },
            onClick = { expanded = true }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            SUITE_SETTINGS_UPDATE_INTERVAL_OPTIONS.forEach { option ->
                val isSelected = option == selectedInterval
                DropdownMenuItem(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    text = {
                        Text(
                            text = suiteSettingsIntervalLabel(option, isRu),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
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
                                modifier = Modifier.size(SuiteSettingsActionIconSize)
                            )
                        }
                    } else {
                        null
                    },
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
internal fun SuiteSettingsToggleRow(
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
    isRu: Boolean,
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val options = remember(isRu) {
        listOf(
            PharosThemeMode.SYSTEM to suiteSettingsText(isRu, "Системная", "System"),
            PharosThemeMode.LIGHT to suiteSettingsText(isRu, "Светлая", "Light"),
            PharosThemeMode.DARK to suiteSettingsText(isRu, "Тёмная", "Dark"),
            PharosThemeMode.AMOLED to "AMOLED"
        )
    }
    val columns = suiteSettingsThemeSelectorColumns(LocalDensity.current.fontScale)

    SegmentedControl(
        options = options,
        selected = selected,
        columns = columns,
        onSelect = onSelect
    )
}

@Composable
private fun EditionSegmentedSelector(
    isRu: Boolean,
    selected: AppEdition,
    onSelect: (AppEdition) -> Unit
) {
    val options = remember(isRu) {
        listOf(
            AppEdition.OFFLINE to suiteSettingsEditionLabel(AppEdition.OFFLINE, isRu),
            AppEdition.STANDARD to suiteSettingsEditionLabel(AppEdition.STANDARD, isRu)
        )
    }

    SegmentedControl(
        options = options,
        selected = selected,
        columns = 2,
        onSelect = onSelect
    )
}

@Composable
private fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    columns: Int,
    onSelect: (T) -> Unit
) {
    val rows = remember(options, columns) {
        options.chunked(columns.coerceAtLeast(1))
    }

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
                rowOptions.forEach { (value, label) ->
                    val isSelected = value == selected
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
                                onClick = { onSelect(value) }
                            )
                            .padding(
                                horizontal = SegmentedItemHorizontalPadding,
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

@Composable
internal fun SuiteRowChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(SuiteSettingsTrailingIconSize)
    )
}
