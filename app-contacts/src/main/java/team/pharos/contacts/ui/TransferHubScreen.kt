package team.pharos.contacts.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.contacts.R
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val LeadingPlateSize = 40.dp
private val LeadingIconSize = 20.dp
private val StatusIconSize = 18.dp
private val StatusBorderWidth = 0.5.dp
private const val DISABLED_ROW_ALPHA = 0.5f
private const val ACTION_COOLDOWN_MS = 700L
private const val STATUS_BANNER_MAX_LINES = 6

private const val KEY_LAST_STATUS = "last_status"
private const val KEY_PHAROS_FILES = "pharos_files"
private const val CONTENT_TYPE_STATUS_BANNER = "status_banner"
private const val CONTENT_TYPE_GROUPED_SECTION = "grouped_section"

internal enum class TransferHubSection(val lazyKey: String) {
    SIM_IMPORT("sim_import"),
    CONTACTS_FILE_VCF("contacts_file_vcf"),
    ENCRYPTED_BACKUP("encrypted_backup"),
    CLOUD_SYNC("cloud_sync")
}

internal fun buildEncryptedBackupFooter(
    baseFooter: String,
    isRussian: Boolean
): String {
    val cipherNote = if (isRussian) {
        "Формат .phvault поддерживает шифрование AES-256, ГОСТ Кузнечик и каскад обоих шифров."
    } else {
        "The .phvault format supports AES-256, GOST Kuznyechik, and Cascade encryption."
    }
    val trimmedBase = baseFooter.trim()
    return if (trimmedBase.isEmpty()) cipherNote else "$trimmedBase $cipherNote"
}

internal fun buildTransferSyncSubtitle(
    syncStatusSummary: String?,
    isOfflineEdition: Boolean,
    offlineSubtitle: String,
    isRussian: Boolean
): String {
    if (isOfflineEdition) {
        return offlineSubtitle.trim()
    }
    val providersLine = if (isRussian) {
        "Google Диск, Яндекс Диск, папка Proton Drive или WebDAV."
    } else {
        "Google Drive, Yandex Disk, Proton Drive folder bridge, or WebDAV."
    }
    val customSummary = syncStatusSummary?.trim()?.takeIf(String::isNotEmpty)
    return if (customSummary != null) {
        "$customSummary\n$providersLine"
    } else {
        providersLine
    }
}

/**
 * Unified screen consolidating SIM card import, contacts file (`.vcf`) transfer,
 * encrypted local `.phvault` backups, and cloud or folder sync configuration.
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
    modifier: Modifier = Modifier,
    onOpenPharosFiles: (() -> Unit)? = null,
    onOpenAuditLog: (() -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val isRussian = rememberIsRussianLocale()
    val safeContactCount = contactCount.coerceAtLeast(0)
    val lastActionAtMs = remember { mutableLongStateOf(0L) }

    val guardedImportSim = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onImportSim)
    val guardedImportVcf = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onImportVcf)
    val guardedExportVcf = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onExportVcf)
    val guardedExportVault = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onExportVault)
    val guardedRestoreVault = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onRestoreVault)
    val guardedOpenSyncSetup = rememberGuardedAction(isBusy, haptics, lastActionAtMs, onOpenSyncSetup)
    val guardedOpenPharosFiles = rememberGuardedAction(isBusy, haptics, lastActionAtMs) {
        onOpenPharosFiles?.invoke()
    }
    val guardedOpenAuditLog = rememberGuardedAction(isBusy, haptics, lastActionAtMs) {
        onOpenAuditLog?.invoke()
    }

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = stringResource(R.string.settings_transfer_hub),
                onBack = onBack,
                backContentDescription = stringResource(R.string.detail_back),
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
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
                    item(key = KEY_LAST_STATUS, contentType = CONTENT_TYPE_STATUS_BANNER) {
                        TransferStatusBanner(message = lastStatusMessage)
                    }
                }

                item(
                    key = TransferHubSection.SIM_IMPORT.lazyKey,
                    contentType = CONTENT_TYPE_GROUPED_SECTION
                ) {
                    SimImportSection(
                        isRussian = isRussian,
                        isBusy = isBusy,
                        onImportSim = guardedImportSim
                    )
                }

                item(
                    key = TransferHubSection.CONTACTS_FILE_VCF.lazyKey,
                    contentType = CONTENT_TYPE_GROUPED_SECTION
                ) {
                    ContactsFileSection(
                        contactCount = safeContactCount,
                        isRussian = isRussian,
                        isBusy = isBusy,
                        onImportVcf = guardedImportVcf,
                        onExportVcf = guardedExportVcf
                    )
                }

                item(
                    key = TransferHubSection.ENCRYPTED_BACKUP.lazyKey,
                    contentType = CONTENT_TYPE_GROUPED_SECTION
                ) {
                    EncryptedBackupSection(
                        isRussian = isRussian,
                        isBusy = isBusy,
                        onExportVault = guardedExportVault,
                        onRestoreVault = guardedRestoreVault
                    )
                }

                item(
                    key = TransferHubSection.CLOUD_SYNC.lazyKey,
                    contentType = CONTENT_TYPE_GROUPED_SECTION
                ) {
                    CloudSyncSection(
                        isOfflineEdition = isOfflineEdition,
                        syncStatusSummary = syncStatusSummary,
                        isRussian = isRussian,
                        isBusy = isBusy,
                        onOpenSyncSetup = guardedOpenSyncSetup,
                        onOpenAuditLog = if (onOpenAuditLog != null) guardedOpenAuditLog else null
                    )
                }

                if (onOpenPharosFiles != null) {
                    item(key = KEY_PHAROS_FILES, contentType = CONTENT_TYPE_GROUPED_SECTION) {
                        OpenPharosFilesSection(
                            isBusy = isBusy,
                            onOpenPharosFiles = guardedOpenPharosFiles
                        )
                    }
                }
            }

            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    color = PharosTheme.colors.accentInk
                )
            }
        }
    }
}

@Composable
private fun rememberIsRussianLocale(): Boolean {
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

private fun transferRowModifier(isBusy: Boolean): Modifier = Modifier
    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    .alpha(if (isBusy) DISABLED_ROW_ALPHA else 1f)
    .semantics { if (isBusy) disabled() }

@Composable
private fun TransferStatusBanner(message: String) {
    val extended = PharosTheme.colors
    val border = remember(extended.isDark, extended.hairline) {
        if (!extended.isDark) {
            BorderStroke(StatusBorderWidth, extended.hairline)
        } else {
            null
        }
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
                maxLines = STATUS_BANNER_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SimImportSection(
    isRussian: Boolean,
    isBusy: Boolean,
    onImportSim: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowModifier = transferRowModifier(isBusy)
    val sectionTitle = if (isRussian) "SIM-карта" else "SIM card"

    PharosGroupedSection(title = sectionTitle) {
        PharosListRow(
            title = stringResource(R.string.settings_sim_import),
            subtitle = stringResource(R.string.settings_sim_import_desc),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.SimCard,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onImportSim,
            modifier = rowModifier
        )
    }
}

@Composable
private fun ContactsFileSection(
    contactCount: Int,
    isRussian: Boolean,
    isBusy: Boolean,
    onImportVcf: (() -> Unit)?,
    onExportVcf: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowModifier = transferRowModifier(isBusy)
    val sectionFooter = if (isRussian) {
        "Обычный файл контактов (.vcf) без шифрования — подходит для переноса в другие приложения и телефоны."
    } else {
        "Standard unencrypted contacts file (.vcf) for moving contacts between apps and devices."
    }

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_vcard),
        footer = sectionFooter
    ) {
        PharosListRow(
            title = stringResource(R.string.vault_vcard_import_title),
            subtitle = stringResource(R.string.vault_vcard_import_subtitle),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.FileDownload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onImportVcf,
            modifier = rowModifier
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.vault_vcard_export_title),
            subtitle = stringResource(R.string.vault_vcard_export_subtitle, contactCount),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.FileUpload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onExportVcf,
            modifier = rowModifier
        )
    }
}

@Composable
private fun EncryptedBackupSection(
    isRussian: Boolean,
    isBusy: Boolean,
    onExportVault: (() -> Unit)?,
    onRestoreVault: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowModifier = transferRowModifier(isBusy)
    val baseFooter = stringResource(R.string.vault_section_encrypted_footer)
    val sectionFooter = remember(baseFooter, isRussian) {
        buildEncryptedBackupFooter(baseFooter = baseFooter, isRussian = isRussian)
    }

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_encrypted),
        footer = sectionFooter
    ) {
        PharosListRow(
            title = stringResource(R.string.vault_export_title),
            subtitle = stringResource(R.string.vault_export_subtitle),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.EnhancedEncryption,
                    containerColor = extended.accentSoft,
                    tint = extended.accentInk
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onExportVault,
            modifier = rowModifier
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.vault_import_title),
            subtitle = stringResource(R.string.vault_import_subtitle),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.LockOpen,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onRestoreVault,
            modifier = rowModifier
        )
    }
}

@Composable
private fun CloudSyncSection(
    isOfflineEdition: Boolean,
    syncStatusSummary: String?,
    isRussian: Boolean,
    isBusy: Boolean,
    onOpenSyncSetup: (() -> Unit)?,
    onOpenAuditLog: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowModifier = transferRowModifier(isBusy)

    val rowTitle = stringResource(
        if (isOfflineEdition) R.string.vault_offline_sync_title else R.string.vault_cloud_sync_title
    )
    val offlineSubtitle = stringResource(R.string.vault_offline_sync_subtitle)
    val rowSubtitle = remember(syncStatusSummary, isOfflineEdition, offlineSubtitle, isRussian) {
        buildTransferSyncSubtitle(
            syncStatusSummary = syncStatusSummary,
            isOfflineEdition = isOfflineEdition,
            offlineSubtitle = offlineSubtitle,
            isRussian = isRussian
        )
    }
    val sectionFooter = if (isOfflineEdition) {
        if (isRussian) {
            "Облачная синхронизация (Google Диск, Яндекс Диск, папка Proton Drive) доступна в стандартной версии."
        } else {
            "Cloud sync (Google Drive, Yandex Disk, Proton Drive folder bridge) is available in the standard edition."
        }
    } else {
        if (isRussian) {
            "Копия шифруется вашей парольной фразой на устройстве до отправки в облако или синхронизируемую папку."
        } else {
            "Contacts are encrypted with your passphrase on this device before saving to cloud storage or a sync folder."
        }
    }
    val rowIcon = if (isOfflineEdition) Icons.Rounded.WifiOff else Icons.Rounded.CloudSync
    val iconContainerColor = if (isOfflineEdition) extended.surfaceSubtle else extended.accentSoft
    val iconTint = if (isOfflineEdition) MaterialTheme.colorScheme.onSurfaceVariant else extended.accentInk

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_sync),
        footer = sectionFooter
    ) {
        PharosListRow(
            title = rowTitle,
            subtitle = rowSubtitle,
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = rowIcon,
                    containerColor = iconContainerColor,
                    tint = iconTint
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onOpenSyncSetup,
            modifier = rowModifier
        )
        if (onOpenAuditLog != null) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            PharosListRow(
                title = stringResource(R.string.vault_audit_log_title),
                subtitle = stringResource(R.string.vault_audit_log_subtitle),
                subtitleMaxLines = 6,
                leading = {
                    TransferIconPlate(
                        icon = Icons.Rounded.Description,
                        containerColor = extended.surfaceSubtle,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailing = { TransferChevronIcon() },
                onClick = onOpenAuditLog,
                modifier = rowModifier
            )
        }
    }
}

@Composable
private fun OpenPharosFilesSection(
    isBusy: Boolean,
    onOpenPharosFiles: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowModifier = transferRowModifier(isBusy)

    PharosGroupedSection {
        PharosListRow(
            title = stringResource(R.string.transfer_open_files_title),
            subtitle = stringResource(R.string.transfer_open_files_subtitle),
            subtitleMaxLines = 6,
            leading = {
                TransferIconPlate(
                    icon = Icons.Rounded.FolderOpen,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { TransferChevronIcon() },
            onClick = onOpenPharosFiles,
            modifier = rowModifier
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
private fun rememberGuardedAction(
    isBusy: Boolean,
    haptics: PharosHaptics,
    lastActionAtMs: MutableLongState,
    onAction: () -> Unit
): (() -> Unit)? {
    val currentOnAction by rememberUpdatedState(onAction)
    return remember(isBusy, haptics, lastActionAtMs) {
        if (isBusy) {
            null
        } else {
            {
                val now = SystemClock.elapsedRealtime()
                if (now - lastActionAtMs.longValue >= ACTION_COOLDOWN_MS) {
                    lastActionAtMs.longValue = now
                    haptics.tick()
                    currentOnAction()
                }
            }
        }
    }
}

@Composable
private fun TransferChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
