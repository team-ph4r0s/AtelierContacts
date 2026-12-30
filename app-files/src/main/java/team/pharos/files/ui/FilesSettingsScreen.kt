package team.pharos.files.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import team.pharos.files.R
import team.pharos.files.core.StorageAccessStatus
import team.pharos.interop.ArcaInstallStatus

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private val SegmentedSelectedBorderWidth = 0.5.dp

private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"
private const val SUPPORT_DOMAIN_PREFIX = "app."
private const val STATUS_PILL_BG_ALPHA = 0.14f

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
fun FilesSettingsScreen(
    editionLabel: String,
    versionName: String,
    showHiddenFiles: Boolean,
    onShowHiddenFilesChange: (Boolean) -> Unit,
    useGridView: Boolean,
    onUseGridViewChange: (Boolean) -> Unit,
    safRootsCount: Int,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onAddSafFolder: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    isOfflineFlavor: Boolean = false,
    onOpenHelpGuide: () -> Unit = {},
    onOpenVaultTab: () -> Unit = {},
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    openFilesOnlyInArca: Boolean = true,
    onOpenFilesOnlyInArcaChange: (Boolean) -> Unit = {},
    arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    onInstallArca: () -> Unit = {},
    storageAccessStatus: StorageAccessStatus = StorageAccessStatus.SAF_OR_SANDBOX_ONLY,
    onRequestAllFilesAccess: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    val isRu = rememberIsRussian()
    var showDisableArcaDialog by remember { mutableStateOf(false) }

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

        // (2) Files, folders & archives
        FilesAndArchivesSection(
            isRu = isRu,
            showHiddenFiles = showHiddenFiles,
            onShowHiddenFilesChange = { enabled ->
                haptics.tick()
                onShowHiddenFilesChange(enabled)
            },
            useGridView = useGridView,
            onUseGridViewChange = { enabled ->
                haptics.tick()
                onUseGridViewChange(enabled)
            },
            storageAccessStatus = storageAccessStatus,
            onRequestAllFilesAccess = {
                haptics.tick()
                onRequestAllFilesAccess()
            },
            safRootsCount = safRootsCount,
            onAddSafFolder = {
                haptics.tick()
                onAddSafFolder()
            },
            onOpenVaultTab = {
                haptics.tick()
                onOpenVaultTab()
            }
        )

        // (2b) Safe file opening via Arca
        ArcaOpeningSection(
            arcaStatus = arcaStatus,
            openFilesOnlyInArca = openFilesOnlyInArca,
            onToggleArcaOnly = { enabled ->
                if (enabled) {
                    haptics.tick()
                    onOpenFilesOnlyInArcaChange(true)
                } else {
                    haptics.warning()
                    showDisableArcaDialog = true
                }
            },
            onInstallArca = {
                haptics.tick()
                onInstallArca()
            }
        )

        // (3) Privacy & data + Updates
        PrivacyAndDataSection(
            isRu = isRu,
            isOfflineFlavor = isOfflineFlavor,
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

    if (showDisableArcaDialog) {
        DisableArcaOnlyDialog(
            onKeepEnabled = { showDisableArcaDialog = false },
            onConfirmDisable = {
                showDisableArcaDialog = false
                haptics.warning()
                onOpenFilesOnlyInArcaChange(false)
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
                text = stringResource(R.string.files_settings_theme_label),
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
                title = stringResource(R.string.files_settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.files_settings_haptics),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun FilesAndArchivesSection(
    isRu: Boolean,
    showHiddenFiles: Boolean,
    onShowHiddenFilesChange: (Boolean) -> Unit,
    useGridView: Boolean,
    onUseGridViewChange: (Boolean) -> Unit,
    storageAccessStatus: StorageAccessStatus,
    onRequestAllFilesAccess: () -> Unit,
    safRootsCount: Int,
    onAddSafFolder: () -> Unit,
    onOpenVaultTab: () -> Unit
) {
    val safeRootsCount = safRootsCount.coerceAtLeast(0)
    val hasAllFilesAccess = storageAccessStatus == StorageAccessStatus.ALL_FILES_GRANTED ||
        storageAccessStatus == StorageAccessStatus.LEGACY_STORAGE_GRANTED
    val storageAccessSubtitle = stringResource(
        if (hasAllFilesAccess) {
            R.string.files_all_access_status_granted_desc
        } else {
            R.string.files_all_access_status_limited_desc
        }
    )

    PharosGroupedSection(
        title = settingsText(isRu, "Файлы, папки и архивы", "Files, folders & archives")
    ) {
        SettingsToggleRow(
            title = stringResource(R.string.files_settings_show_hidden),
            subtitle = stringResource(R.string.files_settings_show_hidden_desc),
            subtitleMaxLines = 6,
            checked = showHiddenFiles,
            onCheckedChange = onShowHiddenFilesChange
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.files_settings_grid_view),
            subtitle = stringResource(R.string.files_settings_grid_view_desc),
            subtitleMaxLines = 6,
            checked = useGridView,
            onCheckedChange = onUseGridViewChange
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.files_all_access_settings_title),
            subtitle = storageAccessSubtitle,
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onRequestAllFilesAccess
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.files_settings_saf_folders),
            subtitle = settingsText(
                isRu,
                "Выберите папки через системный диалог без полного доступа к памяти",
                "Pick specific folders via the system picker without all-files access"
            ),
            subtitleMaxLines = 6,
            meta = safeRootsCount.toString(),
            trailing = { RowChevronIcon() },
            onClick = onAddSafFolder
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Хранилища и архивы", "Vaults & archives"),
            subtitle = settingsText(
                isRu,
                "Зашифрованные архивы .phvault, ZIP и TAR",
                "Encrypted .phvault vaults, ZIP, and TAR archives"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultTab
        )
    }
}

@Composable
private fun ArcaOpeningSection(
    arcaStatus: ArcaInstallStatus,
    openFilesOnlyInArca: Boolean,
    onToggleArcaOnly: (Boolean) -> Unit,
    onInstallArca: () -> Unit
) {
    val isUntrusted = arcaStatus is ArcaInstallStatus.InstalledUntrustedSignature
    val needsInstallAction = arcaStatus !is ArcaInstallStatus.InstalledOfficial

    PharosGroupedSection(title = stringResource(R.string.files_settings_arca_section)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            when (arcaStatus) {
                is ArcaInstallStatus.InstalledOfficial -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.files_settings_arca_status_title),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (arcaStatus.versionName.isNotBlank()) {
                            Spacer(modifier = Modifier.width(PharosSpacing.xs))
                            Text(
                                text = arcaStatus.versionName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.files_settings_arca_status_desc_official),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                ArcaInstallStatus.NotInstalled -> {
                    Text(
                        text = stringResource(R.string.files_settings_arca_status_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.pill),
                        color = PharosTheme.colors.surfaceSubtle,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Text(
                            text = stringResource(R.string.files_settings_arca_status_not_installed),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.files_settings_arca_status_desc_missing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                is ArcaInstallStatus.InstalledUntrustedSignature -> {
                    Text(
                        text = stringResource(R.string.files_settings_arca_status_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.pill),
                        color = PharosTheme.colors.danger.copy(alpha = STATUS_PILL_BG_ALPHA),
                        contentColor = PharosTheme.colors.danger,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Text(
                            text = if (arcaStatus.versionName.isNotBlank()) {
                                stringResource(
                                    R.string.files_settings_arca_status_untrusted_version,
                                    arcaStatus.versionName
                                )
                            } else {
                                stringResource(R.string.files_settings_arca_status_untrusted)
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = PharosTheme.colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = stringResource(R.string.files_settings_arca_status_desc_untrusted),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (needsInstallAction) {
                Spacer(modifier = Modifier.height(2.dp))
                FilledTonalButton(
                    onClick = onInstallArca,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PharosTheme.colors.accentSoft,
                        contentColor = PharosTheme.colors.accentInk
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(ExternalIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(
                            if (isUntrusted) {
                                R.string.files_arca_dialog_reinstall_cta
                            } else {
                                R.string.files_arca_dialog_install_cta
                            }
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        SettingsToggleRow(
            title = stringResource(R.string.files_settings_arca_only_toggle_title),
            subtitle = stringResource(R.string.files_settings_arca_only_toggle_desc),
            subtitleMaxLines = 6,
            checked = openFilesOnlyInArca,
            onCheckedChange = onToggleArcaOnly
        )
    }
}

@Composable
private fun DisableArcaOnlyDialog(
    onKeepEnabled: () -> Unit,
    onConfirmDisable: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onKeepEnabled,
        title = {
            Text(
                text = stringResource(R.string.files_settings_arca_disable_title),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.files_settings_arca_disable_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onKeepEnabled,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_settings_arca_disable_keep),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmDisable,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_settings_arca_disable_confirm),
                    color = PharosTheme.colors.danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun PrivacyAndDataSection(
    isRu: Boolean,
    isOfflineFlavor: Boolean,
    onOpenAuditLog: () -> Unit,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit
) {
    val auditSubtitle = if (isOfflineFlavor) {
        settingsText(
            isRu,
            "Без телеметрии и сетевых разрешений. Проверка журнала локально.",
            "Zero telemetry and no network access. Review the log locally."
        )
    } else {
        settingsText(
            isRu,
            "Без телеметрии. Проверка исходящих запросов локально.",
            "Zero telemetry. Review outbound requests locally."
        )
    }

    PharosGroupedSection(title = settingsText(isRu, "Приватность и данные", "Privacy & data")) {
        PharosListRow(
            title = settingsText(isRu, "Журнал сети", "Network log"),
            subtitle = auditSubtitle,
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
                "Папки, архивы .phvault, контрольные суммы, SFTP и SSH-ключи",
                "Folders, .phvault archives, checksums, SFTP, and SSH keys"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.files_settings_support),
            subtitle = stringResource(R.string.files_settings_support_desc),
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
            title = stringResource(R.string.files_settings_about),
            subtitle = stringResource(R.string.files_settings_about_license_desc),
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
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    subtitleMaxLines: Int = 3
) {
    PharosListRow(
        title = title,
        subtitle = subtitle,
        subtitleMaxLines = subtitleMaxLines,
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
    val systemLabel = stringResource(R.string.files_settings_theme_system)
    val lightLabel = stringResource(R.string.files_settings_theme_light)
    val darkLabel = stringResource(R.string.files_settings_theme_dark)
    val amoledLabel = stringResource(R.string.files_settings_theme_amoled)
    val options = remember(systemLabel, lightLabel, darkLabel, amoledLabel) {
        listOf(
            PharosThemeMode.SYSTEM to systemLabel,
            PharosThemeMode.LIGHT to lightLabel,
            PharosThemeMode.DARK to darkLabel,
            PharosThemeMode.AMOLED to amoledLabel
        )
    }

    val colors = PharosTheme.colors
    val itemShape = RoundedCornerShape(PharosCornerRadius.chip)
    val configuration = LocalConfiguration.current
    val useTwoRows = configuration.fontScale >= 1.15f || configuration.screenWidthDp < 380

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(colors.surfaceSubtle)
            .padding(SegmentedTrackPadding),
        verticalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        val rows = if (useTwoRows) options.chunked(2) else listOf(options)
        rows.forEach { rowOptions ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
            ) {
                rowOptions.forEach { (mode, label) ->
                    val isSelected = mode == selected
                    val containerColor = when {
                        !isSelected -> Color.Transparent
                        colors.isDark -> colors.accentSoft
                        else -> MaterialTheme.colorScheme.surface
                    }
                    val borderStroke = when {
                        !isSelected -> null
                        colors.isDark -> BorderStroke(
                            SegmentedSelectedBorderWidth,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        )
                        else -> BorderStroke(SegmentedSelectedBorderWidth, colors.hairline)
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .clip(itemShape)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { onSelect(mode) }
                            ),
                        shape = itemShape,
                        color = containerColor,
                        border = borderStroke,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        Box(
                            modifier = Modifier.padding(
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
                                    colors.accentInk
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
