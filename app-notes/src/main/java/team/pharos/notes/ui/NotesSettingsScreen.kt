package team.pharos.notes.ui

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
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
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
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.ArcaInstallStatus
import team.pharos.notes.R

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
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
fun NotesSettingsScreen(
    editionLabel: String,
    versionName: String,
    isOfflineFlavor: Boolean,
    notesCount: Int,
    archivedCount: Int,
    trashedCount: Int,
    lockedCount: Int,
    useMasonryGrid: Boolean,
    onUseMasonryGridChange: (Boolean) -> Unit,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenGraph: () -> Unit,
    onExportAllZip: () -> Unit,
    onEmptyTrash: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenHelpGuide: () -> Unit = {},
    onOpenMarkdownCheatSheet: () -> Unit = {},
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    openAttachmentsOnlyInArca: Boolean = true,
    arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    onOpenAttachmentsOnlyInArcaChange: (Boolean) -> Unit = {},
    onInstallArcaInSuite: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    val isRu = rememberIsRussian()
    val safeTrashedCount = trashedCount.coerceAtLeast(0)
    var showEmptyTrashConfirm by rememberSaveable { mutableStateOf(false) }
    var showVoiceLegalNotice by rememberSaveable { mutableStateOf(false) }
    var showDisableArcaOnlyConfirm by rememberSaveable { mutableStateOf(false) }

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
            },
            useMasonryGrid = useMasonryGrid,
            onUseMasonryGridChange = { enabled ->
                haptics.tick()
                onUseMasonryGridChange(enabled)
            }
        )

        // (2) Notes, editor & notebooks
        NotesAndExportSection(
            isRu = isRu,
            notesCount = notesCount,
            archivedCount = archivedCount,
            trashedCount = safeTrashedCount,
            lockedCount = lockedCount,
            onOpenGraph = {
                haptics.tick()
                onOpenGraph()
            },
            onOpenMarkdownCheatSheet = {
                haptics.tick()
                onOpenMarkdownCheatSheet()
            },
            onExportAllZip = {
                haptics.tick()
                onExportAllZip()
            },
            onRequestEmptyTrash = {
                haptics.warning()
                showEmptyTrashConfirm = true
            }
        )

        // (3) Privacy & data + Updates
        PrivacyAndDataSection(
            isRu = isRu,
            isOfflineFlavor = isOfflineFlavor,
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange,
            openAttachmentsOnlyInArca = openAttachmentsOnlyInArca,
            arcaStatus = arcaStatus,
            onArcaOnlyToggleRequest = { enabled ->
                if (enabled) {
                    haptics.tick()
                    onOpenAttachmentsOnlyInArcaChange(true)
                } else {
                    haptics.warning()
                    showDisableArcaOnlyConfirm = true
                }
            },
            onInstallArcaInSuite = {
                haptics.tick()
                onInstallArcaInSuite()
            },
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
            onOpenVoiceLegalNotice = {
                haptics.tick()
                showVoiceLegalNotice = true
            }
        )

        PharosUpdatesSettingsSection(
            isOfflineEdition = isOfflineFlavor,
            intervalDays = updateIntervalDays,
            lastCheckedMillis = updateLastCheckedMillis,
            isChecking = isCheckingUpdate,
            statusMessage = updateStatusMessage,
            onIntervalChange = onUpdateIntervalChange,
            onCheckNow = onCheckUpdateNow,
            onOpenReleasesPage = onOpenReleasesPage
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

    if (showVoiceLegalNotice) {
        VoiceRecordingLegalNoticeDialog(
            onDismiss = {
                haptics.tick()
                showVoiceLegalNotice = false
            }
        )
    }

    if (showDisableArcaOnlyConfirm) {
        DisableArcaOnlyConfirmDialog(
            onConfirm = {
                haptics.warning()
                showDisableArcaOnlyConfirm = false
                onOpenAttachmentsOnlyInArcaChange(false)
            },
            onDismiss = {
                haptics.tick()
                showDisableArcaOnlyConfirm = false
            }
        )
    }

    if (showEmptyTrashConfirm && safeTrashedCount > 0) {
        EmptyTrashConfirmDialog(
            onConfirm = {
                haptics.warning()
                showEmptyTrashConfirm = false
                onEmptyTrash()
            },
            onDismiss = {
                haptics.tick()
                showEmptyTrashConfirm = false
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
    onHapticsEnabledChange: (Boolean) -> Unit,
    useMasonryGrid: Boolean,
    onUseMasonryGridChange: (Boolean) -> Unit
) {
    PharosGroupedSection(title = settingsText(isRu, "Оформление", "Appearance")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.notes_settings_theme_label),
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
                title = stringResource(R.string.notes_settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.notes_settings_haptics),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.notes_settings_masonry_grid),
            subtitle = stringResource(R.string.notes_settings_masonry_grid_desc),
            checked = useMasonryGrid,
            onCheckedChange = onUseMasonryGridChange
        )
    }
}

@Composable
private fun NotesAndExportSection(
    isRu: Boolean,
    notesCount: Int,
    archivedCount: Int,
    trashedCount: Int,
    lockedCount: Int,
    onOpenGraph: () -> Unit,
    onOpenMarkdownCheatSheet: () -> Unit,
    onExportAllZip: () -> Unit,
    onRequestEmptyTrash: () -> Unit
) {
    val safeNotesCount = notesCount.coerceAtLeast(0)
    val safeArchivedCount = archivedCount.coerceAtLeast(0)
    val safeLockedCount = lockedCount.coerceAtLeast(0)
    val notesLabel = pluralStringResource(R.plurals.notes_count, safeNotesCount, safeNotesCount)

    PharosGroupedSection(title = stringResource(R.string.notes_settings_section_notes_export)) {
        PharosListRow(
            title = stringResource(R.string.notes_settings_graph),
            subtitle = stringResource(R.string.notes_settings_graph_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenGraph
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Справочник форматирования", "Formatting guide"),
            subtitle = settingsText(
                isRu,
                "Примеры заголовков, списков, цитат, таблиц и ссылок",
                "Examples of headings, lists, quotes, tables, and links"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenMarkdownCheatSheet
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_export_zip),
            subtitle = settingsText(
                isRu,
                "Сохранить открытые заметки в ZIP-архив ($notesLabel)",
                "Save unlocked notes as a ZIP archive ($notesLabel)"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onExportAllZip
        )
        if (safeArchivedCount > 0 || safeLockedCount > 0) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.notes_settings_library_summary),
                subtitle = stringResource(
                    R.string.notes_settings_library_counts,
                    safeArchivedCount,
                    safeLockedCount
                ),
                subtitleMaxLines = 6
            )
        }
        if (trashedCount > 0) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.notes_settings_empty_trash),
                subtitle = stringResource(R.string.notes_settings_empty_trash_desc),
                subtitleMaxLines = 6,
                meta = pluralStringResource(R.plurals.notes_count, trashedCount, trashedCount),
                trailing = {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = PharosTheme.colors.danger,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                },
                onClick = onRequestEmptyTrash
            )
        }
    }
}

@Composable
private fun PrivacyAndDataSection(
    isRu: Boolean,
    isOfflineFlavor: Boolean,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    openAttachmentsOnlyInArca: Boolean,
    arcaStatus: ArcaInstallStatus,
    onArcaOnlyToggleRequest: (Boolean) -> Unit,
    onInstallArcaInSuite: () -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenVoiceLegalNotice: () -> Unit
) {
    val cloudSyncSubtitle = if (isOfflineFlavor) {
        stringResource(R.string.notes_settings_cloud_sync_offline_desc)
    } else {
        settingsText(
            isRu,
            "Локальная папка или облачное хранилище под вашим паролем",
            "Local folder or cloud storage encrypted with your passphrase"
        )
    }

    PharosGroupedSection(title = settingsText(isRu, "Приватность и данные", "Privacy & data")) {
        PharosListRow(
            title = stringResource(R.string.notes_settings_vault_backup),
            subtitle = stringResource(R.string.notes_settings_vault_backup_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultBackup
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_cloud_sync),
            subtitle = cloudSyncSubtitle,
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_audit_log),
            subtitle = stringResource(R.string.notes_settings_audit_log_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAuditLog
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosScreenProtectionRow(
            enabled = screenProtectionEnabled,
            onCheckedChange = onScreenProtectionChange
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        ArcaStatusSettingsRow(
            arcaStatus = arcaStatus,
            onInstallClick = onInstallArcaInSuite
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.notes_arca_settings_only_title),
            subtitle = stringResource(R.string.notes_arca_settings_only_desc),
            checked = openAttachmentsOnlyInArca,
            onCheckedChange = onArcaOnlyToggleRequest
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_voice_settings_title),
            subtitle = stringResource(R.string.notes_voice_settings_subtitle),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenVoiceLegalNotice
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
                "Оформление текста, списки дел, защита паролем, копии и приватность",
                "Formatting, checklists, password protection, backups, and privacy"
            ),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_support),
            subtitle = stringResource(R.string.notes_settings_support_desc),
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
            title = stringResource(R.string.notes_settings_about),
            subtitle = stringResource(R.string.notes_settings_about_license_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Сборка", "Build"),
            subtitleMaxLines = 6,
            meta = "$versionName · ${shortEditionLabel(editionLabel)}"
        )
    }
}

@Composable
private fun ArcaStatusSettingsRow(
    arcaStatus: ArcaInstallStatus,
    onInstallClick: () -> Unit
) {
    val subtitle = when (arcaStatus) {
        is ArcaInstallStatus.InstalledOfficial ->
            stringResource(R.string.notes_arca_settings_status_desc_installed)
        ArcaInstallStatus.NotInstalled ->
            stringResource(R.string.notes_arca_settings_status_desc_missing)
        is ArcaInstallStatus.InstalledUntrustedSignature ->
            stringResource(R.string.notes_arca_settings_status_desc_untrusted)
    }
    val meta = when (arcaStatus) {
        is ArcaInstallStatus.InstalledOfficial -> {
            val ver = arcaStatus.versionName.trim()
            if (ver.isNotEmpty()) {
                stringResource(R.string.notes_arca_settings_status_installed_version, ver)
            } else {
                stringResource(R.string.notes_arca_settings_status_installed)
            }
        }
        ArcaInstallStatus.NotInstalled ->
            stringResource(R.string.notes_arca_settings_status_not_installed)
        is ArcaInstallStatus.InstalledUntrustedSignature ->
            stringResource(R.string.notes_arca_settings_status_untrusted)
    }
    val needsAction = arcaStatus !is ArcaInstallStatus.InstalledOfficial
    val isUntrusted = arcaStatus is ArcaInstallStatus.InstalledUntrustedSignature

    Column(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = stringResource(R.string.notes_arca_settings_status_title),
            subtitle = subtitle,
            singleLineTitle = false,
            subtitleMaxLines = 6,
            trailing = {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isUntrusted) {
                        PharosTheme.colors.danger
                    } else if (needsAction) {
                        PharosTheme.colors.warning
                    } else {
                        PharosTheme.colors.success
                    },
                    maxLines = 1
                )
            }
        )
        if (needsAction) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(
                    if (isUntrusted) {
                        R.string.notes_arca_settings_reinstall_action
                    } else {
                        R.string.notes_arca_settings_install_action
                    }
                ),
                subtitleMaxLines = 6,
                titleColor = if (isUntrusted) {
                    PharosTheme.colors.danger
                } else {
                    PharosTheme.colors.accentInk
                },
                onClick = onInstallClick
            )
        }
    }
}

@Composable
private fun DisableArcaOnlyConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.notes_arca_disable_confirm_title))
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Text(text = stringResource(R.string.notes_arca_disable_confirm_body))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.notes_arca_disable_confirm_action),
                    color = PharosTheme.colors.danger
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        }
    )
}

@Composable
private fun EmptyTrashConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.notes_settings_empty_trash_confirm_title))
        },
        text = {
            Text(text = stringResource(R.string.notes_settings_empty_trash_confirm_body))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.notes_settings_empty_trash_confirm_action),
                    color = PharosTheme.colors.danger
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        }
    )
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
    val systemLabel = stringResource(R.string.notes_settings_theme_system)
    val lightLabel = stringResource(R.string.notes_settings_theme_light)
    val darkLabel = stringResource(R.string.notes_settings_theme_dark)
    val amoledLabel = stringResource(R.string.notes_settings_theme_amoled)
    val options = remember(systemLabel, lightLabel, darkLabel, amoledLabel) {
        listOf(
            PharosThemeMode.SYSTEM to systemLabel,
            PharosThemeMode.LIGHT to lightLabel,
            PharosThemeMode.DARK to darkLabel,
            PharosThemeMode.AMOLED to amoledLabel
        )
    }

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
                    .weight(if (label.length >= 8) 1.24f else 1f)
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
                        horizontal = 2.dp,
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

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}
