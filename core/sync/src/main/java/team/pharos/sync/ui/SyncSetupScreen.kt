package team.pharos.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.theme.PharosExtendedColors
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState

internal const val SYNC_LARGE_FONT_SCALE = 1.3f

internal object SyncSetupContentTypes {
    const val STATUS = "sync_setup_status"
    const val PROVIDERS = "sync_setup_providers"
    const val ENCRYPTION_AND_SCHEDULE = "sync_setup_encryption_and_schedule"
    const val REVIEW = "sync_setup_review"
}

private val LeadingPlateSize = 40.dp
private val LeadingIconSize = 20.dp
private val StatusSpinnerSize = 20.dp
private val ConnectedIconSize = 18.dp
private val ConnectedLabelMaxWidth = 132.dp
private val ActionButtonShape = RoundedCornerShape(PharosCornerRadius.control)
private val BadgeShape = RoundedCornerShape(PharosCornerRadius.pill)
private val SetupListContentPadding = PaddingValues(
    start = PharosSpacing.screenHorizontal,
    end = PharosSpacing.screenHorizontal,
    top = PharosSpacing.xs,
    bottom = PharosSpacing.xxl
)
private val TouchTargetModifier = Modifier.defaultMinSize(
    minWidth = PharosSpacing.minTouchTarget,
    minHeight = PharosSpacing.minTouchTarget
)

@Composable
internal fun rememberSyncLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        resolveSyncUiLocale(
            configurationLocale = ConfigurationCompat.getLocales(configuration)[0],
            defaultLocale = Locale.getDefault()
        )
    }
}

@Composable
internal fun rememberSyncStrings(): SyncStrings {
    val locale = rememberSyncLocale()
    return remember(locale.toLanguageTag()) { SyncStrings.defaultFor(locale) }
}

internal fun resolveSyncUiLocale(
    configurationLocale: Locale?,
    defaultLocale: Locale = Locale.getDefault()
): Locale = configurationLocale ?: defaultLocale

internal fun resolveSyncDisplayLocale(
    configurationLocale: Locale,
    isRussianStrings: Boolean
): Locale {
    val configIsRu = configurationLocale.language.equals("ru", ignoreCase = true)
    return when {
        configIsRu == isRussianStrings -> configurationLocale
        isRussianStrings -> Locale.forLanguageTag("ru")
        else -> Locale.ENGLISH
    }
}

internal fun stripSyncTrailingEllipsis(text: String): String =
    text.trim().trimEnd('.', '\u2026').trimEnd()

internal fun formatSyncProviderTitle(rawTitle: String, isRussian: Boolean): String {
    val cleaned = stripSyncTrailingEllipsis(rawTitle)
    return if (cleaned.contains("webdav", ignoreCase = true)) {
        if (isRussian) "Nextcloud и свой сервер" else "Nextcloud & private server"
    } else {
        cleaned
    }
}

internal fun shouldStackSyncActions(fontScale: Float): Boolean =
    fontScale.isFinite() && fontScale >= SYNC_LARGE_FONT_SCALE

@Composable
fun SyncSetupScreen(
    state: SyncSetupUiState,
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
    onBack: (() -> Unit)? = null,
    strings: SyncStrings = rememberSyncStrings()
) {
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    val configLocale = rememberSyncLocale()
    val displayLocale = remember(configLocale, strings.isRussian) {
        resolveSyncDisplayLocale(configLocale, strings.isRussian)
    }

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
            contentPadding = SetupListContentPadding,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            item(key = "status", contentType = SyncSetupContentTypes.STATUS) {
                SyncStatusSection(
                    state = state,
                    strings = strings,
                    displayLocale = displayLocale,
                    onSyncNow = onSyncNow,
                    onRequestDisconnect = { showDisconnectConfirm = true }
                )
            }

            item(key = "providers", contentType = SyncSetupContentTypes.PROVIDERS) {
                SyncProvidersSection(
                    activeProvider = state.activeProvider,
                    strings = strings,
                    onConnectGoogleDrive = onConnectGoogleDrive,
                    onConnectYandexDisk = onConnectYandexDisk,
                    onOpenWebDavSetup = onOpenWebDavSetup,
                    onPickSafFolder = onPickSafFolder
                )
            }

            item(
                key = "encryption_and_schedule",
                contentType = SyncSetupContentTypes.ENCRYPTION_AND_SCHEDULE
            ) {
                EncryptionAndScheduleSection(
                    state = state,
                    strings = strings,
                    onSetupPassphrase = onSetupPassphrase,
                    onToggleWifiOnly = onToggleWifiOnly,
                    onToggleChargingOnly = onToggleChargingOnly
                )
            }

            item(key = "review", contentType = SyncSetupContentTypes.REVIEW) {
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
                    onClick = { showDisconnectConfirm = false; onDisconnect() },
                    modifier = TouchTargetModifier
                ) {
                    Text(
                        text = strings.actionDisconnect,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDisconnectConfirm = false },
                    modifier = TouchTargetModifier
                ) {
                    Text(
                        text = strings.actionCancel,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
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
    displayLocale: Locale,
    onSyncNow: () -> Unit,
    onRequestDisconnect: () -> Unit
) {
    val extended = PharosTheme.colors
    val stackActions = shouldStackSyncActions(LocalDensity.current.fontScale)
    val presentation = resolveStatusPresentation(state, strings, extended)
    val lastSyncFormatted = remember(state.status.lastSyncEpochMillis, displayLocale) {
        formatSyncTimestamp(state.status.lastSyncEpochMillis, displayLocale)
    }
    val statusSubtitle = remember(state, lastSyncFormatted, strings) {
        buildStatusSubtitle(state, lastSyncFormatted, strings)
    }
    val shortHash = state.shortSnapshotHash
    val hasError = !state.inlineError.isNullOrBlank() ||
        (state.status.state == SyncState.FAILED && !state.status.errorMessage.isNullOrBlank())
    val errorText = (state.inlineError ?: state.status.errorMessage)?.trim()

    PharosGroupedSection(title = strings.statusSectionTitle) {
        PharosListRow(
            title = presentation.title,
            subtitle = statusSubtitle,
            singleLineTitle = false,
            subtitleMaxLines = 6,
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
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        if (shortHash != null || state.status.pendingChanges > 0) {
            PharosInsetDivider(
                startIndent = if (hasError) PharosSpacing.md else PharosSpacing.listInsetStart
            )
            if (shortHash != null) {
                PharosListRow(
                    title = strings.statusSnapshotLabel,
                    singleLineTitle = false,
                    subtitleMaxLines = 6,
                    trailing = {
                        Text(
                            text = shortHash,
                            style = PharosTextStyles.monoCode,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                    singleLineTitle = false,
                    subtitleMaxLines = 6,
                    trailing = {
                        Text(
                            text = state.status.pendingChanges.toString(),
                            style = PharosTextStyles.tabularNumberBody,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        if (state.isConfigured) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            SyncActionButtons(
                syncNowLabel = strings.actionSyncNow,
                disconnectLabel = strings.actionDisconnect,
                enabled = !state.isSyncingNow,
                stackVertically = stackActions,
                disconnectColor = if (state.isSyncingNow) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    extended.danger
                },
                onSyncNow = onSyncNow,
                onRequestDisconnect = onRequestDisconnect
            )
        }
    }
}

@Composable
private fun SyncActionButtons(
    syncNowLabel: String,
    disconnectLabel: String,
    enabled: Boolean,
    stackVertically: Boolean,
    disconnectColor: Color,
    onSyncNow: () -> Unit,
    onRequestDisconnect: () -> Unit
) {
    val primaryAction: @Composable (Modifier) -> Unit = { buttonModifier ->
        Button(
            onClick = onSyncNow,
            enabled = enabled,
            shape = ActionButtonShape,
            modifier = buttonModifier.then(TouchTargetModifier)
        ) {
            Text(
                text = syncNowLabel,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    val disconnectAction: @Composable (Modifier) -> Unit = { buttonModifier ->
        TextButton(
            onClick = onRequestDisconnect,
            enabled = enabled,
            modifier = buttonModifier.then(TouchTargetModifier)
        ) {
            Text(
                text = disconnectLabel,
                style = MaterialTheme.typography.labelLarge,
                color = disconnectColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    val containerModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
    val rowSpacing = Arrangement.spacedBy(PharosSpacing.xs)
    if (stackVertically) {
        Column(modifier = containerModifier, verticalArrangement = rowSpacing) {
            primaryAction(Modifier.fillMaxWidth())
            disconnectAction(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = containerModifier,
            horizontalArrangement = rowSpacing,
            verticalAlignment = Alignment.CenterVertically
        ) {
            primaryAction(Modifier.weight(1f))
            disconnectAction(Modifier)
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
            rawTitle = strings.providerGoogleDrive,
            subtitle = strings.providerGoogleDriveSubtitle,
            icon = Icons.Rounded.Cloud,
            connected = activeProvider == SyncProviderType.GOOGLE_DRIVE,
            strings = strings,
            onClick = onConnectGoogleDrive
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        ProviderRow(
            rawTitle = strings.providerYandexDisk,
            subtitle = strings.providerYandexDiskSubtitle,
            icon = Icons.Rounded.CloudUpload,
            connected = activeProvider == SyncProviderType.YANDEX_DISK,
            strings = strings,
            onClick = onConnectYandexDisk
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        ProviderRow(
            rawTitle = strings.providerWebDav,
            subtitle = strings.providerWebDavSubtitle,
            icon = Icons.Rounded.Dns,
            connected = activeProvider == SyncProviderType.WEBDAV,
            strings = strings,
            onClick = onOpenWebDavSetup
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        ProviderRow(
            rawTitle = strings.providerProtonDrive,
            subtitle = strings.providerProtonDriveCaption,
            icon = Icons.Rounded.FolderOpen,
            connected = activeProvider == SyncProviderType.PROTON_DRIVE_BRIDGE,
            strings = strings,
            onClick = onPickSafFolder
        )
    }
}

@Composable
private fun ProviderRow(
    rawTitle: String,
    subtitle: String,
    icon: ImageVector,
    connected: Boolean,
    strings: SyncStrings,
    onClick: () -> Unit
) {
    val extended = PharosTheme.colors
    val title = remember(rawTitle, strings.isRussian) {
        formatSyncProviderTitle(rawTitle, strings.isRussian)
    }
    PharosListRow(
        title = title,
        subtitle = subtitle,
        singleLineTitle = false,
        subtitleMaxLines = 6,
        leading = {
            IconPlate(
                icon = icon,
                containerColor = if (connected) extended.accentSoft else extended.surfaceSubtle,
                tint = if (connected) extended.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailing = {
            if (connected) {
                ConnectedIndicator(label = strings.providerConnectedBadge)
            } else {
                SyncNavChevron()
            }
        },
        onClick = onClick
    )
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
            singleLineTitle = false,
            subtitleMaxLines = 6,
            trailing = { SyncNavChevron() },
            onClick = onSetupPassphrase
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        SyncSwitchRow(
            title = strings.wifiOnlyTitle,
            subtitle = strings.wifiOnlySubtitle,
            checked = state.autoSyncWifiOnly,
            onCheckedChange = onToggleWifiOnly
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        SyncSwitchRow(
            title = strings.chargingOnlyTitle,
            subtitle = strings.chargingOnlySubtitle,
            checked = state.autoSyncChargingOnly,
            onCheckedChange = onToggleChargingOnly
        )
    }
}

@Composable
private fun SyncSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    PharosListRow(
        title = title,
        subtitle = subtitle,
        singleLineTitle = false,
        subtitleMaxLines = 6,
        trailing = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
    )
}

@Composable
private fun SyncReviewSection(
    conflictCount: Int,
    strings: SyncStrings,
    onOpenConflicts: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    val extended = PharosTheme.colors
    val warningBadgeBg = remember(extended.warning) {
        extended.warning.copy(alpha = 0.14f)
    }

    PharosGroupedSection(title = strings.reviewSectionTitle) {
        PharosListRow(
            title = strings.conflictsTitle,
            subtitle = strings.conflictsCountSubtitle(conflictCount),
            singleLineTitle = false,
            subtitleMaxLines = 6,
            trailing = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    if (conflictCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(BadgeShape)
                                .background(warningBadgeBg)
                                .padding(horizontal = PharosSpacing.xs, vertical = 3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = conflictCount.toString(),
                                style = PharosTextStyles.tabularNumberCaption,
                                color = extended.warning,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    SyncNavChevron()
                }
            },
            onClick = onOpenConflicts
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = strings.auditLogTitle,
            subtitle = strings.auditLogSubtitle,
            singleLineTitle = false,
            subtitleMaxLines = 6,
            trailing = { SyncNavChevron() },
            onClick = onOpenAuditLog
        )
    }
}

@Composable
private fun SyncNavChevron() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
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
            contentDescription = null,
            tint = extended.accentInk,
            modifier = Modifier.size(ConnectedIconSize)
        )
        Text(
            text = stripSyncTrailingEllipsis(label),
            style = MaterialTheme.typography.labelMedium,
            color = extended.accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = ConnectedLabelMaxWidth)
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
    extended: PharosExtendedColors
): StatusPresentation {
    val mutedTint = MaterialTheme.colorScheme.onSurfaceVariant
    val effectiveState = if (!state.isConfigured || !state.enabled) {
        SyncState.UNCONFIGURED
    } else {
        state.status.state
    }
    return when (effectiveState) {
        SyncState.SYNCING -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusSyncing), Icons.Rounded.CloudSync, extended.accentSoft, extended.accentInk)
        SyncState.SUCCEEDED -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusSynced), Icons.Rounded.CloudDone, extended.success.copy(alpha = 0.14f), extended.success)
        SyncState.FAILED -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusError), Icons.Rounded.ErrorOutline, extended.danger.copy(alpha = 0.14f), extended.danger)
        SyncState.OFFLINE -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusOffline), Icons.Rounded.CloudOff, extended.warning.copy(alpha = 0.14f), extended.warning)
        SyncState.IDLE -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusIdle), Icons.Rounded.CloudQueue, extended.accentSoft, extended.accentInk)
        SyncState.UNCONFIGURED -> StatusPresentation(stripSyncTrailingEllipsis(strings.statusDisabled), Icons.Rounded.CloudOff, extended.surfaceSubtle, mutedTint)
    }
}

internal fun buildStatusSubtitle(
    state: SyncSetupUiState,
    lastSyncFormatted: String?,
    strings: SyncStrings
): String? {
    if (!state.isConfigured) return null
    val parts = buildList {
        state.activeProvider?.let { provider ->
            add(formatSyncProviderTitle(strings.providerTitle(provider), strings.isRussian))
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
