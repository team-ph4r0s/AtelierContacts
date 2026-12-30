package team.pharos.messages.ui

import android.os.Build
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.WarningAmber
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
import team.pharos.design.components.PharosUpdatesSettingsSection
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.ArcaInstallStatus
import team.pharos.messages.R

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val StatusIconSize = 16.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private val SegmentedSelectedBorderWidth = 0.5.dp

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
fun MessagesSettingsScreen(
    editionLabel: String,
    versionName: String,
    isDefaultSmsApp: Boolean,
    hasAllCorePermissions: Boolean,
    flagSecureEnabled: Boolean,
    quarantinedCount: Int,
    auditEntriesCount: Int,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
    onFlagSecureChange: (Boolean) -> Unit,
    onOpenBlocked: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onClearAuditLog: () -> Unit,
    onOpenHelpGuide: () -> Unit,
    onOpenSupport: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier,
    isOfflineFlavor: Boolean = false,
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {},
    openAttachmentsOnlyInArca: Boolean = true,
    arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    onOpenAttachmentsOnlyInArcaChange: (Boolean) -> Unit = {},
    onInstallArca: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    val isRu = rememberIsRussian()
    var showClearAuditConfirm by remember { mutableStateOf(false) }
    var showDisableArcaWarning by remember { mutableStateOf(false) }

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

        // (2) Privacy & Messaging
        PrivacyAndMessagingSection(
            isRu = isRu,
            isDefaultSmsApp = isDefaultSmsApp,
            hasAllCorePermissions = hasAllCorePermissions,
            flagSecureEnabled = flagSecureEnabled,
            quarantinedCount = quarantinedCount,
            onRequestDefaultSms = {
                haptics.tick()
                onRequestDefaultSms()
            },
            onRequestPermissions = {
                haptics.tick()
                onRequestPermissions()
            },
            onFlagSecureChange = { enabled ->
                haptics.tick()
                onFlagSecureChange(enabled)
            },
            onOpenBlocked = {
                haptics.tick()
                onOpenBlocked()
            }
        )

        // (2b) Safe attachment opening (Arca & guest sandbox)
        SafeAttachmentsSection(
            isRu = isRu,
            arcaStatus = arcaStatus,
            openAttachmentsOnlyInArca = openAttachmentsOnlyInArca,
            onInstallArca = {
                haptics.tick()
                onInstallArca()
            },
            onToggleOpenOnlyInArca = { enabled ->
                haptics.tick()
                if (!enabled && openAttachmentsOnlyInArca) {
                    showDisableArcaWarning = true
                } else {
                    onOpenAttachmentsOnlyInArcaChange(enabled)
                }
            }
        )

        // (3) Backup & Sync + Updates
        BackupAndSyncSection(
            isRu = isRu,
            isOfflineFlavor = isOfflineFlavor,
            auditEntriesCount = auditEntriesCount,
            onExportBackup = {
                haptics.tick()
                onExportBackup()
            },
            onImportBackup = {
                haptics.tick()
                onImportBackup()
            },
            onOpenAuditLog = {
                haptics.tick()
                onOpenAuditLog()
            },
            onRequestClearAudit = {
                haptics.tick()
                showClearAuditConfirm = true
            }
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

        // (4) Help & About
        HelpAndAboutSection(
            isRu = isRu,
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenHelpGuide = {
                haptics.tick()
                onOpenHelpGuide()
            },
            onOpenSupport = {
                haptics.tick()
                onOpenSupport()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            }
        )
    }

    if (showDisableArcaWarning) {
        DisableArcaWarningDialog(
            onConfirmAllowGuest = {
                showDisableArcaWarning = false
                haptics.warning()
                onOpenAttachmentsOnlyInArcaChange(false)
            },
            onKeepArcaOnly = {
                showDisableArcaWarning = false
                haptics.tick()
            }
        )
    }

    if (showClearAuditConfirm) {
        AlertDialog(
            onDismissRequest = { showClearAuditConfirm = false },
            title = {
                Text(
                    text = settingsText(
                        isRu,
                        "Очистить журнал сети?",
                        "Clear network log?"
                    )
                )
            },
            text = {
                Text(
                    text = settingsText(
                        isRu,
                        "Все локальные записи о сетевых обращениях будут удалены.",
                        "All local outbound request entries will be removed."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAuditConfirm = false
                        haptics.confirm()
                        onClearAuditLog()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = settingsText(isRu, "Очистить", "Clear"),
                        color = PharosTheme.colors.accentInk
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearAuditConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = settingsText(isRu, "Отмена", "Cancel"))
                }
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
                text = settingsText(isRu, "Тема", "Theme"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            ThemeModeSegmentedSelector(
                isRu = isRu,
                selected = themeMode,
                onSelect = onThemeModeChange
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SettingsToggleRow(
                title = settingsText(isRu, "Динамические цвета", "Dynamic color"),
                subtitle = settingsText(
                    isRu,
                    "Использовать палитру обоев системы",
                    "Use system wallpaper palette"
                ),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = settingsText(isRu, "Тактильный отклик", "Haptics"),
            subtitle = settingsText(
                isRu,
                "Короткая вибрация при действиях",
                "Subtle vibration feedback on actions"
            ),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun PrivacyAndMessagingSection(
    isRu: Boolean,
    isDefaultSmsApp: Boolean,
    hasAllCorePermissions: Boolean,
    flagSecureEnabled: Boolean,
    quarantinedCount: Int,
    onRequestDefaultSms: () -> Unit,
    onRequestPermissions: () -> Unit,
    onFlagSecureChange: (Boolean) -> Unit,
    onOpenBlocked: () -> Unit
) {
    val safeQuarantinedCount = quarantinedCount.coerceAtLeast(0)

    PharosGroupedSection(
        title = settingsText(isRu, "Приватность и сообщения", "Privacy & messaging")
    ) {
        PharosListRow(
            title = settingsText(isRu, "SMS по умолчанию", "Default SMS app"),
            subtitle = if (isDefaultSmsApp) {
                stringResource(R.string.settings_default_sms_exclusive_active)
            } else {
                stringResource(R.string.settings_default_sms_exclusive_inactive)
            },
            meta = if (isDefaultSmsApp) {
                settingsText(isRu, "Активно", "Active")
            } else {
                settingsText(isRu, "Назначить", "Set")
            },
            trailing = if (isDefaultSmsApp) null else ({ RowChevronIcon() }),
            onClick = if (isDefaultSmsApp) null else onRequestDefaultSms,
            subtitleMaxLines = 6
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Разрешения SMS и контактов", "SMS & contacts permissions"),
            subtitle = if (hasAllCorePermissions) {
                settingsText(
                    isRu,
                    "Основные разрешения предоставлены",
                    "Core permissions granted"
                )
            } else {
                settingsText(
                    isRu,
                    "Нужны для чтения, отправки и уведомлений",
                    "Required for reading, sending, and notifications"
                )
            },
            meta = if (hasAllCorePermissions) {
                settingsText(isRu, "Готово", "Granted")
            } else {
                settingsText(isRu, "Выдать", "Grant")
            },
            trailing = if (hasAllCorePermissions) null else ({ RowChevronIcon() }),
            onClick = if (hasAllCorePermissions) null else onRequestPermissions,
            subtitleMaxLines = 6
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = settingsText(isRu, "Защита от скриншотов", "Screen protection"),
            subtitle = settingsText(
                isRu,
                "Блокирует скриншоты и превью в меню задач",
                "Blocks screenshots and recents previews"
            ),
            checked = flagSecureEnabled,
            onCheckedChange = onFlagSecureChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Скрытие на экране блокировки", "Lock-screen redaction"),
            subtitle = settingsText(
                isRu,
                "На заблокированном экране не видно отправителя и текста",
                "Sender and text hidden on lock screen"
            ),
            meta = settingsText(isRu, "Всегда", "Always on"),
            singleLineTitle = false,
            subtitleMaxLines = 6
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Правила спама и карантин", "Local spam rules & quarantine"),
            subtitle = settingsText(
                isRu,
                "По номеру, началу номера или слову в тексте",
                "By number, number prefix or word"
            ),
            meta = if (safeQuarantinedCount > 0) safeQuarantinedCount.toString() else null,
            trailing = { RowChevronIcon() },
            onClick = onOpenBlocked,
            subtitleMaxLines = 6
        )
    }
}

@Composable
private fun SafeAttachmentsSection(
    isRu: Boolean,
    arcaStatus: ArcaInstallStatus,
    openAttachmentsOnlyInArca: Boolean,
    onInstallArca: () -> Unit,
    onToggleOpenOnlyInArca: (Boolean) -> Unit
) {
    val isUntrustedArca = arcaStatus is ArcaInstallStatus.InstalledUntrustedSignature
    val (statusSubtitle, statusMeta, metaColor) = when (arcaStatus) {
        is ArcaInstallStatus.InstalledOfficial -> Triple(
            if (arcaStatus.versionName.isNotBlank()) {
                stringResource(R.string.settings_arca_status_official, arcaStatus.versionName)
            } else {
                stringResource(R.string.settings_arca_status_official_no_version)
            },
            stringResource(R.string.settings_arca_meta_official),
            PharosTheme.colors.success
        )

        is ArcaInstallStatus.InstalledUntrustedSignature -> Triple(
            if (arcaStatus.versionName.isNotBlank()) {
                stringResource(R.string.settings_arca_status_untrusted, arcaStatus.versionName)
            } else {
                stringResource(R.string.settings_arca_status_untrusted_no_version)
            },
            stringResource(R.string.settings_arca_meta_blocked),
            PharosTheme.colors.warning
        )

        ArcaInstallStatus.NotInstalled -> Triple(
            stringResource(R.string.settings_arca_status_not_installed),
            stringResource(R.string.settings_arca_meta_missing),
            PharosTheme.colors.warning
        )
    }

    PharosGroupedSection(
        title = stringResource(R.string.settings_section_safe_attachments)
    ) {
        PharosListRow(
            title = stringResource(R.string.settings_arca_status_title),
            subtitle = statusSubtitle,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    if (isUntrustedArca) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = metaColor,
                            modifier = Modifier.size(StatusIconSize)
                        )
                    }
                    Text(
                        text = statusMeta,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = metaColor,
                        textAlign = TextAlign.End,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            singleLineTitle = false,
            subtitleMaxLines = 6
        )

        if (arcaStatus !is ArcaInstallStatus.InstalledOfficial) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = PharosSpacing.md,
                        end = PharosSpacing.md,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.sm
                    )
            ) {
                FilledTonalButton(
                    onClick = onInstallArca,
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = if (isUntrustedArca) {
                            settingsText(isRu, "Переустановить Arca", "Reinstall Arca")
                        } else {
                            stringResource(R.string.arca_install_via_suite)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.settings_arca_only_title),
            subtitle = stringResource(R.string.settings_arca_only_desc),
            checked = openAttachmentsOnlyInArca,
            onCheckedChange = onToggleOpenOnlyInArca
        )
    }
}

@Composable
private fun BackupAndSyncSection(
    isRu: Boolean,
    isOfflineFlavor: Boolean,
    auditEntriesCount: Int,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onRequestClearAudit: () -> Unit
) {
    val safeAuditCount = auditEntriesCount.coerceAtLeast(0)

    PharosGroupedSection(
        title = settingsText(isRu, "Резервная копия и синхронизация", "Backup & sync")
    ) {
        PharosListRow(
            title = settingsText(isRu, "Экспорт резервной копии (.phvault)", "Export encrypted backup (.phvault)"),
            subtitle = settingsText(
                isRu,
                "Сообщения и правила с шифрованием перед записью",
                "Messages and rules encrypted before writing"
            ),
            trailing = { RowChevronIcon() },
            onClick = onExportBackup,
            subtitleMaxLines = 6
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Импорт резервной копии (.phvault)", "Import encrypted backup (.phvault)"),
            subtitle = settingsText(
                isRu,
                "Восстановление из зашифрованного файла или облачной папки",
                "Restore from an encrypted file or cloud folder bridge"
            ),
            trailing = { RowChevronIcon() },
            onClick = onImportBackup,
            subtitleMaxLines = 6
        )

        if (!isOfflineFlavor) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = settingsText(isRu, "Журнал сети", "Local network audit"),
                subtitle = settingsText(
                    isRu,
                    "Без телеметрии. Проверка исходящих запросов локально.",
                    "Zero telemetry. Review outbound requests locally."
                ),
                meta = safeAuditCount.toString(),
                trailing = { RowChevronIcon() },
                onClick = onOpenAuditLog,
                subtitleMaxLines = 6
            )
            if (safeAuditCount > 0) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = settingsText(isRu, "Очистить журнал сети", "Clear network log"),
                    titleColor = PharosTheme.colors.accentInk,
                    onClick = onRequestClearAudit,
                    subtitleMaxLines = 6
                )
            }
        }
    }
}

@Composable
private fun HelpAndAboutSection(
    isRu: Boolean,
    editionLabel: String,
    versionName: String,
    onOpenHelpGuide: () -> Unit,
    onOpenSupport: () -> Unit,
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
        title = settingsText(isRu, "Справка и о приложении", "Help & about")
    ) {
        PharosListRow(
            title = settingsText(isRu, "Справка и руководство", "Help & guide"),
            subtitle = settingsText(
                isRu,
                "Роль SMS, сегменты, коды, спам, ссылки и копии .phvault",
                "SMS role, segments, OTP codes, spam rules, links, and .phvault backups"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide,
            subtitleMaxLines = 6
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Поддержать Pharos Team", "Support Pharos Team"),
            subtitle = settingsText(
                isRu,
                "Помогите развивать приватные приложения без рекламы.",
                "Help keep private, ad-free apps growing."
            ),
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ExternalIconSize)
                )
            },
            onClick = onOpenSupport,
            subtitleMaxLines = 6
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Сборка", "Build"),
            meta = "$versionName · ${shortEditionLabel(editionLabel)}",
            subtitleMaxLines = 6
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = settingsText(isRu, "Лицензия и правовые уведомления", "License & legal notices"),
            subtitle = settingsText(
                isRu,
                "GPL-3.0-or-later и уведомления раздела 7(b)",
                "GPL-3.0-or-later and Section 7(b) notices"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout,
            subtitleMaxLines = 6
        )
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
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        },
        onClick = { onCheckedChange(!checked) },
        subtitleMaxLines = 6
    )
}

@Composable
private fun ThemeModeSegmentedSelector(
    isRu: Boolean,
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val systemLabel = settingsText(isRu, "Системная", "System")
    val lightLabel = settingsText(isRu, "Светлая", "Light")
    val darkLabel = settingsText(isRu, "Тёмная", "Dark")
    val amoledLabel = "AMOLED"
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
