package team.pharos.dialer.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.util.Locale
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
import team.pharos.dialer.R
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.telecom.SimAccountInfo

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private const val SPEED_DIAL_SLOT_COUNT = 9
private const val SUPPORT_DOMAIN_PREFIX = "app."
private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"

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

@Suppress("UNUSED_PARAMETER")
@Composable
fun DialerSettingsScreen(
    editionLabel: String,
    versionName: String,
    isDefaultDialer: Boolean,
    simAccounts: List<SimAccountInfo>,
    selectedSimIndex: Int,
    onSelectSimIndex: (Int) -> Unit,
    recordingConfig: RecordingConfig,
    blocklistCount: Int,
    speedDialCount: Int,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    onRequestDefaultDialer: () -> Unit,
    onOpenDiagnostic: () -> Unit,
    onOpenBlocklist: () -> Unit,
    onOpenSpeedDial: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenSupportUrl: () -> Unit,
    onOpenAbout: () -> Unit,
    showSupportBanner: Boolean = false,
    onSupportBannerLater: () -> Unit = {},
    onSupportBannerDismissForever: () -> Unit = {},
    modifier: Modifier = Modifier,
    recordingRulesCount: Int = 0,
    onOpenRecordingRules: () -> Unit = {},
    onOpenHelpGuide: () -> Unit = {},
    isOfflineEdition: Boolean = false,
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    val isRu = rememberIsRussian()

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

        // (2) Phone & SIM + Call Recording
        PhoneAndSimSection(
            isDefaultDialer = isDefaultDialer,
            simAccounts = simAccounts,
            selectedSimIndex = selectedSimIndex,
            onSelectSimIndex = { index ->
                haptics.tick()
                onSelectSimIndex(index)
            },
            speedDialCount = speedDialCount,
            blocklistCount = blocklistCount,
            onRequestDefaultDialer = {
                haptics.tick()
                onRequestDefaultDialer()
            },
            onOpenSpeedDial = {
                haptics.tick()
                onOpenSpeedDial()
            },
            onOpenBlocklist = {
                haptics.tick()
                onOpenBlocklist()
            }
        )

        CallRecordingSection(
            isRu = isRu,
            recordingConfig = recordingConfig,
            recordingRulesCount = recordingRulesCount,
            onOpenDiagnostic = {
                haptics.tick()
                onOpenDiagnostic()
            },
            onOpenRecordingRules = {
                haptics.tick()
                onOpenRecordingRules()
            }
        )

        // (3) Privacy & Data + Updates
        SyncAndPrivacySection(
            isRu = isRu,
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange,
            onOpenCloudSync = {
                haptics.tick()
                onOpenCloudSync()
            },
            onOpenAuditLog = {
                haptics.tick()
                onOpenAuditLog()
            }
        )

        PharosUpdatesSettingsSection(
            isOfflineEdition = isOfflineEdition,
            intervalDays = updateIntervalDays,
            lastCheckedMillis = updateLastCheckedMillis,
            isChecking = isCheckingUpdate,
            statusMessage = updateStatusMessage,
            onIntervalChange = onUpdateIntervalChange,
            onCheckNow = onCheckUpdateNow,
            onOpenReleasesPage = onOpenReleasesPage
        )

        // (4) Support & About
        ProjectAndSupportSection(
            isRu = isRu,
            editionLabel = editionLabel,
            isOfflineEdition = isOfflineEdition,
            versionName = versionName,
            onOpenHelpGuide = {
                haptics.tick()
                onOpenHelpGuide()
            },
            onOpenSupportUrl = {
                haptics.tick()
                onOpenSupportUrl()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            }
        )
    }
}

@Composable
private fun PhoneAndSimSection(
    isDefaultDialer: Boolean,
    simAccounts: List<SimAccountInfo>,
    selectedSimIndex: Int,
    onSelectSimIndex: (Int) -> Unit,
    speedDialCount: Int,
    blocklistCount: Int,
    onRequestDefaultDialer: () -> Unit,
    onOpenSpeedDial: () -> Unit,
    onOpenBlocklist: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.settings_phone_sim_section)) {
        PharosListRow(
            title = stringResource(R.string.settings_default_dialer),
            subtitle = if (isDefaultDialer) {
                stringResource(R.string.dialer_is_default)
            } else {
                stringResource(R.string.settings_default_dialer_prompt)
            },
            subtitleMaxLines = 6,
            trailing = {
                if (isDefaultDialer) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                } else {
                    RowChevronIcon()
                }
            },
            onClick = if (isDefaultDialer) null else onRequestDefaultDialer
        )

        if (simAccounts.size > 1) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            DefaultSimRow(
                simAccounts = simAccounts,
                selectedSimIndex = selectedSimIndex,
                onSelectSimIndex = onSelectSimIndex
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.keypad_speed_dial),
            subtitle = stringResource(R.string.settings_speed_dial_desc),
            subtitleMaxLines = 6,
            meta = stringResource(
                R.string.settings_speed_dial_count,
                speedDialCount.coerceIn(0, SPEED_DIAL_SLOT_COUNT),
                SPEED_DIAL_SLOT_COUNT
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenSpeedDial
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.blocklist_title),
            subtitle = stringResource(R.string.settings_blocklist_desc),
            subtitleMaxLines = 6,
            meta = blocklistCount.coerceAtLeast(0).toString(),
            trailing = { RowChevronIcon() },
            onClick = onOpenBlocklist
        )
    }
}

@Composable
private fun DefaultSimRow(
    simAccounts: List<SimAccountInfo>,
    selectedSimIndex: Int,
    onSelectSimIndex: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val safeIndex = selectedSimIndex.coerceIn(0, simAccounts.lastIndex)
    val selectedSim = simAccounts[safeIndex]
    val selectedLabel = selectedSim.label.ifBlank {
        stringResource(R.string.keypad_sim_label, (safeIndex + 1).toString())
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = stringResource(R.string.settings_default_sim),
            subtitle = selectedLabel,
            subtitleMaxLines = 6,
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
            simAccounts.forEachIndexed { index, account ->
                val isSelected = index == safeIndex
                val label = account.label.ifBlank {
                    stringResource(R.string.keypad_sim_label, (index + 1).toString())
                }
                DropdownMenuItem(
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                    text = {
                        Text(
                            text = label,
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
                                modifier = Modifier.size(ExternalIconSize)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectSimIndex(index)
                    }
                )
            }
        }
    }
}

@Composable
private fun CallRecordingSection(
    isRu: Boolean,
    recordingConfig: RecordingConfig,
    recordingRulesCount: Int,
    onOpenDiagnostic: () -> Unit,
    onOpenRecordingRules: () -> Unit
) {
    val modeLabel = when (recordingConfig.autoRecordMode) {
        AutoRecordMode.OFF -> stringResource(R.string.recording_mode_off)
        AutoRecordMode.ALL_CALLS -> stringResource(R.string.recording_mode_all)
        AutoRecordMode.UNKNOWN_ONLY -> stringResource(R.string.recording_mode_unknown)
        AutoRecordMode.ALLOWLIST_ONLY -> stringResource(R.string.recording_mode_allowlist)
        AutoRecordMode.EXCEPT_DENYLIST -> stringResource(R.string.recording_mode_except_denylist)
    }

    val formatLabel = when (recordingConfig.preferredFormat) {
        RecordingFormat.M4A -> stringResource(R.string.rec_diag_format_m4a)
        RecordingFormat.OPUS -> stringResource(R.string.rec_diag_format_opus)
        RecordingFormat.WAV -> stringResource(R.string.rec_diag_format_wav)
    }

    PharosGroupedSection(title = stringResource(R.string.settings_recording_section)) {
        PharosListRow(
            title = stringResource(R.string.settings_recording_diagnostic),
            subtitle = stringResource(
                R.string.settings_recording_summary,
                modeLabel,
                formatLabel
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenDiagnostic
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Правила записи", "Recording rules"),
            subtitle = settingsText(
                isRu,
                "Разрешённые и исключённые номера для автозаписи",
                "Allowlist and denylist numbers for automatic recording"
            ),
            subtitleMaxLines = 6,
            meta = if (recordingRulesCount > 0) recordingRulesCount.toString() else null,
            trailing = { RowChevronIcon() },
            onClick = onOpenRecordingRules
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            ThemeModeSegmentedSelector(
                selected = themeMode,
                onSelect = onThemeModeChange
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_dynamic_color),
                subtitleMaxLines = 6,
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
            subtitleMaxLines = 6,
            trailing = {
                Switch(
                    checked = hapticsEnabled,
                    onCheckedChange = onHapticsEnabledChange
                )
            },
            onClick = { onHapticsEnabledChange(!hapticsEnabled) }
        )
    }
}

@Composable
private fun SyncAndPrivacySection(
    isRu: Boolean,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    PharosGroupedSection(
        title = settingsText(isRu, "Приватность и данные", "Privacy & data")
    ) {
        PharosListRow(
            title = stringResource(R.string.settings_cloud_sync),
            subtitle = stringResource(R.string.settings_cloud_sync_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_audit_log),
            subtitle = stringResource(R.string.settings_audit_log_desc),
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
    isOfflineEdition: Boolean,
    versionName: String,
    onOpenHelpGuide: () -> Unit,
    onOpenSupportUrl: () -> Unit,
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
                "Запись звонков, поиск, группировка +7/8, защита от спама и приватность",
                "Call recording, smart search, +7/8 grouping, spam, and privacy"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_support_link),
            subtitle = stringResource(R.string.settings_support_desc),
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
            onClick = onOpenSupportUrl
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_about_license),
            subtitle = stringResource(R.string.settings_about_license_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Сборка", "Build"),
            subtitleMaxLines = 6,
            meta = compactBuildMeta(
                versionName = versionName,
                isRu = isRu,
                isOfflineEdition = isOfflineEdition,
                editionLabel = editionLabel
            )
        )
    }
}

private fun compactBuildMeta(
    versionName: String,
    isRu: Boolean,
    isOfflineEdition: Boolean,
    editionLabel: String
): String {
    val normalized = editionLabel.trim()
    val looksOffline = isOfflineEdition ||
        normalized.contains("offline", ignoreCase = true) ||
        normalized.contains("офлайн", ignoreCase = true)
    val shortEdition = if (looksOffline) {
        settingsText(isRu, "Офлайн", "Offline")
    } else {
        settingsText(isRu, "Стандартная", "Standard")
    }
    return "$versionName · $shortEdition"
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
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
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
