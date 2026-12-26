package team.pharos.contacts.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SimCard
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
    modifier: Modifier = Modifier,
    onOpenPharosFiles: (() -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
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
                    item(key = "last_status", contentType = "status_banner") {
                        TransferStatusBanner(message = lastStatusMessage)
                    }
                }

                item(key = "import_export", contentType = "grouped_section") {
                    ImportExportSection(
                        contactCount = safeContactCount,
                        isBusy = isBusy,
                        onImportSim = guardedImportSim,
                        onImportVcf = guardedImportVcf,
                        onExportVcf = guardedExportVcf
                    )
                }

                item(key = "encrypted_backup", contentType = "grouped_section") {
                    EncryptedBackupSection(
                        isBusy = isBusy,
                        onExportVault = guardedExportVault,
                        onRestoreVault = guardedRestoreVault
                    )
                }

                item(key = "encrypted_sync", contentType = "grouped_section") {
                    EncryptedSyncSection(
                        isOfflineEdition = isOfflineEdition,
                        syncStatusSummary = syncStatusSummary,
                        isBusy = isBusy,
                        onOpenSyncSetup = guardedOpenSyncSetup
                    )
                }

                if (onOpenPharosFiles != null) {
                    item(key = "pharos_files", contentType = "grouped_section") {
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
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ImportExportSection(
    contactCount: Int,
    isBusy: Boolean,
    onImportSim: (() -> Unit)?,
    onImportVcf: (() -> Unit)?,
    onExportVcf: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f
    val rowModifier = Modifier
        .alpha(rowAlpha)
        .semantics { if (isBusy) disabled() }

    PharosGroupedSection(title = stringResource(R.string.settings_contacts_section)) {
        PharosListRow(
            title = stringResource(R.string.settings_sim_import),
            subtitle = stringResource(R.string.settings_sim_import_desc),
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
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.vault_vcard_import_title),
            subtitle = stringResource(R.string.vault_vcard_import_subtitle),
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
    isBusy: Boolean,
    onExportVault: (() -> Unit)?,
    onRestoreVault: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f
    val rowModifier = Modifier
        .alpha(rowAlpha)
        .semantics { if (isBusy) disabled() }

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_encrypted),
        footer = stringResource(R.string.vault_section_encrypted_footer)
    ) {
        PharosListRow(
            title = stringResource(R.string.vault_export_title),
            subtitle = stringResource(R.string.vault_export_subtitle),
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
private fun EncryptedSyncSection(
    isOfflineEdition: Boolean,
    syncStatusSummary: String?,
    isBusy: Boolean,
    onOpenSyncSetup: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f
    val rowModifier = Modifier
        .alpha(rowAlpha)
        .semantics { if (isBusy) disabled() }

    val rowTitle = stringResource(
        if (isOfflineEdition) R.string.vault_offline_sync_title else R.string.vault_cloud_sync_title
    )
    val defaultSubtitle = stringResource(
        if (isOfflineEdition) {
            R.string.vault_offline_sync_subtitle
        } else {
            R.string.vault_cloud_sync_subtitle
        }
    )
    val customSummary = syncStatusSummary?.trim()?.takeIf(String::isNotEmpty)
    val rowSubtitle = customSummary ?: defaultSubtitle
    val sectionFooter = if (isOfflineEdition && customSummary != null) {
        stringResource(R.string.vault_offline_sync_subtitle)
    } else {
        null
    }
    val rowIcon = if (isOfflineEdition) Icons.Rounded.Folder else Icons.Rounded.CloudSync

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_sync),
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
            modifier = rowModifier
        )
    }
}

@Composable
private fun OpenPharosFilesSection(
    isBusy: Boolean,
    onOpenPharosFiles: (() -> Unit)?
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f
    val rowModifier = Modifier
        .alpha(rowAlpha)
        .semantics { if (isBusy) disabled() }

    PharosGroupedSection {
        PharosListRow(
            title = stringResource(R.string.transfer_open_files_title),
            subtitle = stringResource(R.string.transfer_open_files_subtitle),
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
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
