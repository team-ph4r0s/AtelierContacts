package team.pharos.contacts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val LeadingPlateSize = 40.dp
private val LeadingIconSize = 20.dp
private val StatusIconSize = 18.dp
private val StatusBorderWidth = 0.5.dp
private const val DISABLED_ROW_ALPHA = 0.5f

@Immutable
private data class TransferHubStrings(
    val title: String,
    val backDescription: String,
    val sectionImportExport: String,
    val importSimTitle: String,
    val importSimSubtitle: String,
    val importVcfTitle: String,
    val importVcfSubtitle: String,
    val exportVcfTitle: String,
    val exportVcfSubtitle: (Int) -> String,
    val sectionEncryptedBackup: String,
    val sectionEncryptedBackupFooter: String,
    val exportVaultTitle: String,
    val exportVaultSubtitle: String,
    val restoreVaultTitle: String,
    val restoreVaultSubtitle: String,
    val sectionEncryptedSync: String,
    val sectionEncryptedSyncFooterOffline: String,
    val sectionEncryptedSyncFooterStandard: String,
    val syncOfflineTitle: String,
    val syncOfflineSubtitle: String,
    val syncStandardTitle: String,
    val syncStandardSubtitle: String
)

private val EnglishTransferHubStrings = TransferHubStrings(
    title = "Transfer and backup",
    backDescription = "Back",
    sectionImportExport = "Import & export",
    importSimTitle = "Import from SIM card",
    importSimSubtitle = "Copy saved numbers from your SIM card",
    importVcfTitle = "Import .vcf (vCard)",
    importVcfSubtitle = "Add contacts from a standard .vcf file",
    exportVcfTitle = "Export all to .vcf",
    exportVcfSubtitle = { count -> "Save ${formatContactsCountEn(count)} in a standard .vcf file" },
    sectionEncryptedBackup = "Encrypted backup",
    sectionEncryptedBackupFooter = "Protected with your passphrase on this device before saving.",
    exportVaultTitle = "Export .phvault backup",
    exportVaultSubtitle = "Save an encrypted backup file with your passphrase",
    restoreVaultTitle = "Restore .phvault backup",
    restoreVaultSubtitle = "Recover contacts from an encrypted backup file",
    sectionEncryptedSync = "Encrypted sync",
    sectionEncryptedSyncFooterOffline = "Offline edition syncs only with a folder you choose on this device.",
    sectionEncryptedSyncFooterStandard = "Keep your backup updated in a local folder or optional cloud storage.",
    syncOfflineTitle = "Local folder sync",
    syncOfflineSubtitle = "Choose a folder on this device for encrypted copies",
    syncStandardTitle = "Folder and cloud sync",
    syncStandardSubtitle = "Set up a local folder or optional cloud storage"
)

private val RussianTransferHubStrings = TransferHubStrings(
    title = "Перенос и копии",
    backDescription = "Назад",
    sectionImportExport = "Импорт и экспорт",
    importSimTitle = "Импорт с SIM-карты",
    importSimSubtitle = "Скопировать сохранённые номера с SIM-карты",
    importVcfTitle = "Импорт .vcf (vCard)",
    importVcfSubtitle = "Добавить контакты из файла .vcf",
    exportVcfTitle = "Экспорт всех в .vcf",
    exportVcfSubtitle = { count -> "Сохранить ${formatContactsCountRu(count)} в файле .vcf" },
    sectionEncryptedBackup = "Зашифрованная копия",
    sectionEncryptedBackupFooter = "Копия защищается вашей парольной фразой на устройстве перед сохранением.",
    exportVaultTitle = "Экспорт .phvault",
    exportVaultSubtitle = "Сохранить зашифрованную копию с парольной фразой",
    restoreVaultTitle = "Восстановление из .phvault",
    restoreVaultSubtitle = "Вернуть контакты из зашифрованной копии",
    sectionEncryptedSync = "Шифрованная синхронизация",
    sectionEncryptedSyncFooterOffline = "Офлайн-версия работает только с выбранной папкой на устройстве.",
    sectionEncryptedSyncFooterStandard = "Поддерживайте копию актуальной в локальной папке или облаке.",
    syncOfflineTitle = "Локальная папка",
    syncOfflineSubtitle = "Выберите папку на устройстве для зашифрованных копий",
    syncStandardTitle = "Папка и облако",
    syncStandardSubtitle = "Настройте локальную папку или облачное хранилище"
)

/**
 * Unified screen consolidating SIM import, vCard transfer, encrypted `.phvault` backups,
 * and encrypted folder/cloud sync configuration.
 */
@Composable
fun TransferHubScreen(
    contactCount: Int,
    isBusy: Boolean,
    isOfflineEdition: Boolean,
    lastStatusMessage: String?,
    syncStatusSummary: String?,
    onBack: () -> Unit,
    onImportSim: () -> Unit,
    onImportVcf: () -> Unit,
    onExportVcf: () -> Unit,
    onExportVault: () -> Unit,
    onRestoreVault: () -> Unit,
    onOpenSyncSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = rememberTransferHubStrings()
    val haptics = rememberPharosHaptics()
    val safeContactCount = contactCount.coerceAtLeast(0)

    val triggerAction: (() -> Unit) -> (() -> Unit)? = { action ->
        if (isBusy) {
            null
        } else {
            {
                haptics.tick()
                action()
            }
        }
    }

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = strings.title,
                onBack = onBack,
                backContentDescription = strings.backDescription,
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PharosTheme.colors.accentInk
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.xxl
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                if (!lastStatusMessage.isNullOrBlank()) {
                    item(key = "last_status") {
                        TransferStatusBanner(message = lastStatusMessage)
                    }
                }

                item(key = "import_export") {
                    ImportExportSection(
                        strings = strings,
                        contactCount = safeContactCount,
                        isBusy = isBusy,
                        onImportSim = triggerAction(onImportSim),
                        onImportVcf = triggerAction(onImportVcf),
                        onExportVcf = triggerAction(onExportVcf)
                    )
                }

                item(key = "encrypted_backup") {
                    EncryptedBackupSection(
                        strings = strings,
                        isBusy = isBusy,
                        onExportVault = triggerAction(onExportVault),
                        onRestoreVault = triggerAction(onRestoreVault)
                    )
                }

                item(key = "encrypted_sync") {
                    EncryptedSyncSection(
                        strings = strings,
                        isOfflineEdition = isOfflineEdition,
                        syncStatusSummary = syncStatusSummary,
                        isBusy = isBusy,
                        onOpenSyncSetup = triggerAction(onOpenSyncSetup)
                    )
                }
            }
        }
    }
}

@Composable
private fun TransferStatusBanner(message: String) {
    val extended = PharosTheme.colors
    val border = if (!extended.isDark) {
        BorderStroke(StatusBorderWidth, extended.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = extended.surfaceSubtle,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = extended.accentInk,
                modifier = Modifier.size(StatusIconSize)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ImportExportSection(
    strings: TransferHubStrings,
    contactCount: Int,
    isBusy: Boolean,
    onImportSim: (() -> Unit)?,
    onImportVcf: (() -> Unit)?,
    onExportVcf: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection(title = strings.sectionImportExport) {
        PharosListRow(
            title = strings.importSimTitle,
            subtitle = strings.importSimSubtitle,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.SimCard,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onImportSim,
            modifier = Modifier.alpha(rowAlpha)
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = strings.importVcfTitle,
            subtitle = strings.importVcfSubtitle,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.FileDownload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onImportVcf,
            modifier = Modifier.alpha(rowAlpha)
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = strings.exportVcfTitle,
            subtitle = strings.exportVcfSubtitle(contactCount),
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.FileUpload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onExportVcf,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun EncryptedBackupSection(
    strings: TransferHubStrings,
    isBusy: Boolean,
    onExportVault: (() -> Unit)?,
    onRestoreVault: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection(
        title = strings.sectionEncryptedBackup,
        footer = strings.sectionEncryptedBackupFooter
    ) {
        PharosListRow(
            title = strings.exportVaultTitle,
            subtitle = strings.exportVaultSubtitle,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.EnhancedEncryption,
                    containerColor = extended.accentSoft,
                    tint = extended.accentInk
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onExportVault,
            modifier = Modifier.alpha(rowAlpha)
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = strings.restoreVaultTitle,
            subtitle = strings.restoreVaultSubtitle,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.LockOpen,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onRestoreVault,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun EncryptedSyncSection(
    strings: TransferHubStrings,
    isOfflineEdition: Boolean,
    syncStatusSummary: String?,
    isBusy: Boolean,
    onOpenSyncSetup: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    val rowTitle = if (isOfflineEdition) strings.syncOfflineTitle else strings.syncStandardTitle
    val defaultSubtitle = if (isOfflineEdition) {
        strings.syncOfflineSubtitle
    } else {
        strings.syncStandardSubtitle
    }
    val rowSubtitle = syncStatusSummary?.trim()?.takeIf(String::isNotEmpty) ?: defaultSubtitle
    val sectionFooter = if (isOfflineEdition) {
        strings.sectionEncryptedSyncFooterOffline
    } else {
        strings.sectionEncryptedSyncFooterStandard
    }
    val rowIcon = if (isOfflineEdition) Icons.Rounded.Folder else Icons.Rounded.CloudSync

    PharosGroupedSection(
        title = strings.sectionEncryptedSync,
        footer = sectionFooter
    ) {
        PharosListRow(
            title = rowTitle,
            subtitle = rowSubtitle,
            leading = {
                TransferIconPlate(
                    icon = rowIcon,
                    containerColor = extended.accentSoft,
                    tint = extended.accentInk
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onOpenSyncSetup,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun TransferIconPlate(
    icon: ImageVector,
    containerColor: Color,
    tint: Color
) {
    Box(
        modifier = Modifier
            .size(LeadingPlateSize)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(LeadingIconSize)
        )
    }
}

@Composable
private fun TransferChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun rememberTransferHubStrings(): TransferHubStrings {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
    }
    return remember(locale.language) {
        if (locale.language.equals("ru", ignoreCase = true)) {
            RussianTransferHubStrings
        } else {
            EnglishTransferHubStrings
        }
    }
}

private fun formatContactsCountEn(count: Int): String =
    if (count == 1) "1 contact" else "$count contacts"

private fun formatContactsCountRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "контактов"
        mod10 == 1 -> "контакт"
        mod10 in 2..4 -> "контакта"
        else -> "контактов"
    }
    return "$count $word"
}
