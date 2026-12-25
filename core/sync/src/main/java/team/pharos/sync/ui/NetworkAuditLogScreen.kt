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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.network.NetworkAuditEntry

private val BlockedBadgeShape = RoundedCornerShape(PharosCornerRadius.chip)

@Composable
fun NetworkAuditLogScreen(
    entries: List<NetworkAuditEntry>,
    onBack: () -> Unit,
    onClearLog: () -> Unit,
    modifier: Modifier = Modifier,
    strings: SyncStrings = remember { SyncStrings.defaultFor() }
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    val sortedEntries = remember(entries) {
        entries.sortedByDescending { it.timestampMillis }
    }
    val blockedCount = remember(sortedEntries) {
        sortedEntries.count { it.blocked }
    }
    val subtitle = remember(sortedEntries.size, blockedCount, strings) {
        strings.auditSubtitle(total = sortedEntries.size, blocked = blockedCount).ifEmpty { null }
    }

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = strings.auditScreenTitle,
                subtitle = subtitle,
                onBack = onBack,
                backContentDescription = strings.backContentDescription,
                showBottomHairline = true,
                actions = {
                    if (sortedEntries.isNotEmpty()) {
                        TextButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Text(
                                text = strings.auditClearAction,
                                style = MaterialTheme.typography.labelLarge,
                                color = PharosTheme.colors.accentInk
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (sortedEntries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.VerifiedUser,
                    title = strings.auditEmptyTitle,
                    description = strings.auditEmptyDescription
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(bottom = PharosSpacing.xxl)
            ) {
                item(key = "privacy_note") {
                    Text(
                        text = strings.auditPrivacyNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = PharosSpacing.md,
                                vertical = PharosSpacing.sm
                            )
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                }

                itemsIndexed(
                    items = sortedEntries,
                    key = { index, entry ->
                        "${entry.timestampMillis}-${entry.method}-${entry.host}-${entry.sanitizedPath}-$index"
                    }
                ) { index, entry ->
                    NetworkAuditRow(
                        entry = entry,
                        strings = strings
                    )
                    if (index < sortedEntries.lastIndex) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = strings.auditClearConfirmTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Text(
                    text = strings.auditClearConfirmBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearLog()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = strings.auditClearAction,
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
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
private fun NetworkAuditRow(
    entry: NetworkAuditEntry,
    strings: SyncStrings
) {
    val extended = PharosTheme.colors
    val statusColor = resolveStatusColor(entry = entry, extended = extended)
    val timestampText = remember(entry.timestampMillis) {
        formatAuditTimestamp(entry.timestampMillis)
    }
    val bytesSummary = remember(entry.requestBytes, entry.responseBytes, strings) {
        "${strings.auditRequestPrefix}${formatByteCount(entry.requestBytes)} " +
            "${strings.auditResponsePrefix}${formatByteCount(entry.responseBytes)}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = entry.method,
                    style = PharosTextStyles.monoCode.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (entry.blocked) {
                    Box(
                        modifier = Modifier
                            .clip(BlockedBadgeShape)
                            .background(extended.danger.copy(alpha = 0.14f))
                            .padding(horizontal = PharosSpacing.xs, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.auditBlockedBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = extended.danger
                        )
                    }
                } else {
                    Text(
                        text = if (entry.statusCode > 0) entry.statusCode.toString() else "—",
                        style = PharosTextStyles.monoCode.copy(fontWeight = FontWeight.Medium),
                        color = statusColor
                    )
                }
                Text(
                    text = entry.host,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = timestampText,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            text = entry.sanitizedPath,
            style = PharosTextStyles.monoCode,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Text(
                text = bytesSummary,
                style = PharosTextStyles.monoCode,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entry.durationMs > 0L) {
                Text(
                    text = "${entry.durationMs} ${strings.auditDurationSuffix}",
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!entry.errorNote.isNullOrBlank()) {
            Text(
                text = entry.errorNote,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.blocked) extended.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun resolveStatusColor(
    entry: NetworkAuditEntry,
    extended: team.pharos.design.theme.PharosExtendedColors
): Color = when {
    entry.blocked -> extended.danger
    entry.statusCode in 200..299 -> extended.success
    entry.statusCode in 300..499 -> extended.warning
    entry.statusCode >= 500 -> extended.danger
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
