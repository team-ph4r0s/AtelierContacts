package team.pharos.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState

private val LeadingPlateSize = 40.dp
private val LeadingIconSize = 20.dp
private val StatusSpinnerSize = 20.dp
private val ActionButtonShape = RoundedCornerShape(PharosCornerRadius.control)
private val BadgeShape = RoundedCornerShape(PharosCornerRadius.pill)

@Composable
fun SyncSetupScreen(
    state: SyncSetupUiState,
    onBack: (() -> Unit)? = null,
    onConnectGoogleDrive: () -> Unit,
    onConnectYandexDisk: () -> Unit,
    onOpenWebDavSetup: () -> Unit,
    onPickSafFolder: () -> Unit,
    onDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onSetupPassphrase: () -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleChargingOnly: (Boolean) -> Unit,
    onOpenConflicts: () -> Unit,
    onOpenAuditLog: () -> Unit,
    modifier: Modifier = Modifier,
    strings: SyncStrings = remember { SyncStrings.defaultFor() }
) {
    var showDisconnectConfirm by remember { mutableStateOf(false) }

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = strings.screenTitle,
                onBack = onBack,
                backContentDescription = strings.backContentDescription
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(key = "status") {
                SyncStatusSection(
                    state = state,
                    strings = strings,
                    onSyncNow = onSyncNow,
                    onRequestDisconnect = { showDisconnectConfirm = true }
                )
            }

            item(key = "providers") {
                SyncProvidersSection(
                    activeProvider = state.activeProvider,
                    strings = strings,
                    onConnectGoogleDrive = onConnectGoogleDrive,
                    onConnectYandexDisk = onConnectYandexDisk,
                    onOpenWebDavSetup = onOpenWebDavSetup,
                    onPickSafFolder = onPickSafFolder
                )
            }

            item(key = "encryption_and_schedule") {
                EncryptionAndScheduleSection(
                    state = state,
                    strings = strings,
                    onSetupPassphrase = onSetupPassphrase,
                    onToggleWifiOnly = onToggleWifiOnly,
                    onToggleChargingOnly = onToggleChargingOnly
                )
            }

            item(key = "review") {
                SyncReviewSection(
                    conflictCount = state.conflictCount,
                    strings = strings,
                    onOpenConflicts = onOpenConflicts,
                    onOpenAuditLog = onOpenAuditLog
                )
            }
        }
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = strings.disconnectConfirmTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = strings.disconnectConfirmBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectConfirm = false
                        onDisconnect()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.actionDisconnect,
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.actionCancel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }
}

@Composable
private fun SyncStatusSection(
    state: SyncSetupUiState,
    strings: SyncStrings,
    onSyncNow: () -> Unit,
    onRequestDisconnect: () -> Unit
) {
    val extended = PharosTheme.colors
    val presentation = resolveStatusPresentation(state, strings, extended)
    val lastSyncFormatted = remember(state.status.lastSyncEpochMillis) {
        formatSyncTimestamp(state.status.lastSyncEpochMillis)
    }
    val statusSubtitle = buildStatusSubtitle(
        state = state,
        lastSyncFormatted = lastSyncFormatted,
        strings = strings
    )
    val shortHash = state.shortSnapshotHash
    val hasError = !state.inlineError.isNullOrBlank() ||
        (state.status.state == SyncState.FAILED && !state.status.errorMessage.isNullOrBlank())
    val errorText = state.inlineError ?: state.status.errorMessage

    PharosGroupedSection(title = strings.statusSectionTitle) {
        PharosListRow(
            title = presentation.title,
            subtitle = statusSubtitle,
            leading = {
                IconPlate(
                    icon = presentation.icon,
                    containerColor = presentation.containerColor,
                    tint = presentation.tint
                )
            },
            trailing = if (state.isSyncingNow) {
                {
                    CircularProgressIndicator(
                        modifier = Modifier.size(StatusSpinnerSize),
                        strokeWidth = 2.dp,
                        color = extended.accentInk
                    )
                }
            } else {
                null
            }
        )

        if (hasError && !errorText.isNullOrBlank()) {
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = extended.danger,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
            )
        }

        if (shortHash != null || state.status.pendingChanges > 0) {
            PharosInsetDivider(
                startIndent = if (hasError) PharosSpacing.md else PharosSpacing.listInsetStart
            )
            if (shortHash != null) {
                PharosListRow(
                    title = strings.statusSnapshotLabel,
                    trailing = {
                        Text(
                            text = shortHash,
                            style = PharosTextStyles.monoCode,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                )
            }
            if (state.status.pendingChanges > 0) {
                if (shortHash != null) {
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                }
                PharosListRow(
                    title = strings.statusPendingChangesLabel,
                    trailing = {
                        Text(
                            text = state.status.pendingChanges.toString(),
                            style = PharosTextStyles.tabularNumberBody,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                )
            }
        }

        if (state.isConfigured) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onSyncNow,
                    enabled = !state.isSyncingNow,
                    shape = ActionButtonShape,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.actionSyncNow,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
                TextButton(
                    onClick = onRequestDisconnect,
                    enabled = !state.isSyncingNow,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.actionDisconnect,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (state.isSyncingNow) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            extended.danger
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncProvidersSection(
    activeProvider: SyncProviderType?,
    strings: SyncStrings,
    onConnectGoogleDrive: () -> Unit,
    onConnectYandexDisk: () -> Unit,
    onOpenWebDavSetup: () -> Unit,
    onPickSafFolder: () -> Unit
) {
    PharosGroupedSection(title = strings.providersSectionTitle) {
        ProviderRow(
            title = strings.providerGoogleDrive,
            subtitle = strings.providerGoogleDriveSubtitle,
            icon = Icons.Rounded.Cloud,
            connected = activeProvider == SyncProviderType.GOOGLE_DRIVE,
            connectedBadge = strings.providerConnectedBadge,
            onClick = onConnectGoogleDrive
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

        ProviderRow(
            title = strings.providerYandexDisk,
            subtitle = strings.providerYandexDiskSubtitle,
            icon = Icons.Rounded.CloudUpload,
            connected = activeProvider == SyncProviderType.YANDEX_DISK,
            connectedBadge = strings.providerConnectedBadge,
            onClick = onConnectYandexDisk
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

        ProviderRow(
            title = strings.providerWebDav,
            subtitle = strings.providerWebDavSubtitle,
            icon = Icons.Rounded.Dns,
            connected = activeProvider == SyncProviderType.WEBDAV,
            connectedBadge = strings.providerConnectedBadge,
            onClick = onOpenWebDavSetup
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

        ProtonDriveProviderRow(
            title = strings.providerProtonDrive,
            caption = strings.providerProtonDriveCaption,
            connected = activeProvider == SyncProviderType.PROTON_DRIVE_BRIDGE,
            connectedBadge = strings.providerConnectedBadge,
            onClick = onPickSafFolder
        )
    }
}

@Composable
private fun ProviderRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    connected: Boolean,
    connectedBadge: String,
    onClick: () -> Unit
) {
    val extended = PharosTheme.colors
    PharosListRow(
        title = title,
        subtitle = subtitle,
        leading = {
            IconPlate(
                icon = icon,
                containerColor = if (connected) extended.accentSoft else extended.surfaceSubtle,
                tint = if (connected) extended.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailing = {
            if (connected) {
                ConnectedIndicator(label = connectedBadge)
            } else {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        onClick = onClick
    )
}

@Composable
private fun ProtonDriveProviderRow(
    title: String,
    caption: String,
    connected: Boolean,
    connectedBadge: String,
    onClick: () -> Unit
) {
    val extended = PharosTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconPlate(
                icon = Icons.Rounded.FolderOpen,
                containerColor = if (connected) extended.accentSoft else extended.surfaceSubtle,
                tint = if (connected) extended.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            if (connected) {
                ConnectedIndicator(label = connectedBadge)
            } else {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EncryptionAndScheduleSection(
    state: SyncSetupUiState,
    strings: SyncStrings,
    onSetupPassphrase: () -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleChargingOnly: (Boolean) -> Unit
) {
    PharosGroupedSection(title = strings.encryptionSectionTitle) {
        PharosListRow(
            title = strings.passphraseTitle,
            subtitle = if (state.passphraseConfigured) {
                strings.passphraseConfiguredSubtitle
            } else {
                strings.passphraseMissingSubtitle
            },
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            onClick = onSetupPassphrase
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = strings.wifiOnlyTitle,
            subtitle = strings.wifiOnlySubtitle,
            trailing = {
                Switch(
                    checked = state.autoSyncWifiOnly,
                    onCheckedChange = onToggleWifiOnly
                )
            },
            onClick = { onToggleWifiOnly(!state.autoSyncWifiOnly) }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = strings.chargingOnlyTitle,
            subtitle = strings.chargingOnlySubtitle,
            trailing = {
                Switch(
                    checked = state.autoSyncChargingOnly,
                    onCheckedChange = onToggleChargingOnly
                )
            },
            onClick = { onToggleChargingOnly(!state.autoSyncChargingOnly) }
        )
    }
}

@Composable
private fun SyncReviewSection(
    conflictCount: Int,
    strings: SyncStrings,
    onOpenConflicts: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    val extended = PharosTheme.colors
    PharosGroupedSection(title = strings.reviewSectionTitle) {
        PharosListRow(
            title = strings.conflictsTitle,
            subtitle = strings.conflictsCountSubtitle(conflictCount),
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    if (conflictCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(BadgeShape)
                                .background(extended.warning.copy(alpha = 0.14f))
                                .padding(horizontal = PharosSpacing.xs, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = conflictCount.toString(),
                                style = PharosTextStyles.tabularNumberCaption,
                                color = extended.warning
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            onClick = onOpenConflicts
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = strings.auditLogTitle,
            subtitle = strings.auditLogSubtitle,
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            onClick = onOpenAuditLog
        )
    }
}

@Composable
private fun IconPlate(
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
private fun ConnectedIndicator(label: String) {
    val extended = PharosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Check,
            contentDescription = label,
            tint = extended.accentInk,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = extended.accentInk,
            maxLines = 1
        )
    }
}

private data class StatusPresentation(
    val title: String,
    val icon: ImageVector,
    val containerColor: Color,
    val tint: Color
)

@Composable
private fun resolveStatusPresentation(
    state: SyncSetupUiState,
    strings: SyncStrings,
    extended: team.pharos.design.theme.PharosExtendedColors
): StatusPresentation {
    if (!state.isConfigured || !state.enabled) {
        return StatusPresentation(
            title = strings.statusDisabled,
            icon = Icons.Rounded.CloudOff,
            containerColor = extended.surfaceSubtle,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    return when (state.status.state) {
        SyncState.SYNCING -> StatusPresentation(
            title = strings.statusSyncing,
            icon = Icons.Rounded.CloudSync,
            containerColor = extended.accentSoft,
            tint = extended.accentInk
        )
        SyncState.SUCCEEDED -> StatusPresentation(
            title = strings.statusSynced,
            icon = Icons.Rounded.CloudDone,
            containerColor = extended.success.copy(alpha = 0.14f),
            tint = extended.success
        )
        SyncState.FAILED -> StatusPresentation(
            title = strings.statusError,
            icon = Icons.Rounded.ErrorOutline,
            containerColor = extended.danger.copy(alpha = 0.14f),
            tint = extended.danger
        )
        SyncState.OFFLINE -> StatusPresentation(
            title = strings.statusOffline,
            icon = Icons.Rounded.CloudOff,
            containerColor = extended.warning.copy(alpha = 0.14f),
            tint = extended.warning
        )
        SyncState.IDLE -> StatusPresentation(
            title = strings.statusIdle,
            icon = Icons.Rounded.CloudQueue,
            containerColor = extended.accentSoft,
            tint = extended.accentInk
        )
        SyncState.UNCONFIGURED -> StatusPresentation(
            title = strings.statusDisabled,
            icon = Icons.Rounded.CloudOff,
            containerColor = extended.surfaceSubtle,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun buildStatusSubtitle(
    state: SyncSetupUiState,
    lastSyncFormatted: String?,
    strings: SyncStrings
): String? {
    if (!state.isConfigured) return null
    val parts = buildList {
        state.activeProvider?.let { provider ->
            add(strings.providerTitle(provider))
        }
        state.connectedAccountLabel?.takeIf { it.isNotBlank() }?.let { account ->
            add(account)
        } ?: state.remoteEndpoint?.takeIf { it.isNotBlank() }?.let { endpoint ->
            add(endpoint)
        }
        if (lastSyncFormatted != null) {
            add("${strings.statusLastSyncPrefix} $lastSyncFormatted")
        } else {
            add(strings.statusNotSyncedYet)
        }
    }
    return parts.joinToString(separator = " · ")
}
