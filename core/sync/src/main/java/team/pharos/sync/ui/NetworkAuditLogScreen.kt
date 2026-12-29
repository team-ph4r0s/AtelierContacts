package team.pharos.sync.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosExtendedColors
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.sync.network.NetworkAuditEntry

internal object NetworkAuditContentTypes {
    const val PRIVACY_NOTE = "network_audit_privacy_note"
    const val ENTRY = "network_audit_entry"
}

private val BlockedBadgeShape = RoundedCornerShape(PharosCornerRadius.chip)
private val AuditListContentPadding = PaddingValues(bottom = PharosSpacing.xxl)
private val AuditRowSpacing = Arrangement.spacedBy(PharosSpacing.xxs)
private val AuditMetaSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val AuditMetricsSpacing = Arrangement.spacedBy(PharosSpacing.sm)
private val AuditMetricsVerticalSpacing = Arrangement.spacedBy(PharosSpacing.xxs)
private val AuditTouchTargetModifier = Modifier.defaultMinSize(
    minWidth = PharosSpacing.minTouchTarget,
    minHeight = PharosSpacing.minTouchTarget
)

internal fun formatAuditBlockedBadge(
    rawBadge: String,
    isRussian: Boolean
): String {
    val trimmed = stripSyncTrailingEllipsis(rawBadge)
    if (trimmed.isEmpty()) {
        return if (isRussian) "Заблокировано" else "Blocked"
    }
    val hasLetters = trimmed.any { it.isLetter() }
    val isAllCaps = hasLetters && trimmed.none { it.isLowerCase() }
    if (!isAllCaps) return trimmed
    val locale = if (isRussian) Locale.forLanguageTag("ru") else Locale.ENGLISH
    val lowered = trimmed.lowercase(locale)
    return lowered.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
}

internal fun buildNetworkAuditEntryKey(
    index: Int,
    entry: NetworkAuditEntry
): String = "${entry.timestampMillis}|${entry.method}|${entry.host}|${entry.sanitizedPath}|${entry.statusCode}|${entry.blocked}|$index"

internal fun shouldStackAuditHeader(fontScale: Float): Boolean =
    fontScale.isFinite() && fontScale >= SYNC_LARGE_FONT_SCALE

@Composable
fun NetworkAuditLogScreen(
    entries: List<NetworkAuditEntry>,
    onBack: () -> Unit,
    onClearLog: () -> Unit,
    modifier: Modifier = Modifier,
    strings: SyncStrings = rememberSyncStrings()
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
    val blockedBadgeLabel = remember(strings.auditBlockedBadge, strings.isRussian) {
        formatAuditBlockedBadge(
            rawBadge = strings.auditBlockedBadge,
            isRussian = strings.isRussian
        )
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
                            modifier = AuditTouchTargetModifier
                        ) {
                            Text(
                                text = strings.auditClearAction,
                                style = MaterialTheme.typography.labelLarge,
                                color = PharosTheme.colors.accentInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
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
                contentPadding = AuditListContentPadding
            ) {
                item(
                    key = "privacy_note",
                    contentType = NetworkAuditContentTypes.PRIVACY_NOTE
                ) {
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
                    key = ::buildNetworkAuditEntryKey,
                    contentType = { _, _ -> NetworkAuditContentTypes.ENTRY }
                ) { index, entry ->
                    NetworkAuditRow(
                        entry = entry,
                        blockedBadgeLabel = blockedBadgeLabel,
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
                    modifier = AuditTouchTargetModifier
                ) {
                    Text(
                        text = strings.auditClearAction,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearConfirm = false },
                    modifier = AuditTouchTargetModifier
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NetworkAuditRow(
    entry: NetworkAuditEntry,
    blockedBadgeLabel: String,
    strings: SyncStrings
) {
    val extended = PharosTheme.colors
    val stackHeader = shouldStackAuditHeader(LocalDensity.current.fontScale)
    val statusColor = resolveStatusColor(entry = entry, extended = extended)
    val blockedBadgeBg = remember(extended.danger) {
        extended.danger.copy(alpha = 0.14f)
    }
    val monoCode = PharosTextStyles.monoCode
    val monoMediumStyle = remember(monoCode) {
        monoCode.copy(fontWeight = FontWeight.Medium)
    }
    val labelSmall = MaterialTheme.typography.labelSmall
    val badgeTextStyle = remember(labelSmall) {
        labelSmall.copy(fontWeight = FontWeight.Medium)
    }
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
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = AuditRowSpacing
    ) {
        if (stackHeader) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = AuditRowSpacing
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = AuditMetaSpacing,
                    verticalArrangement = AuditRowSpacing
                ) {
                    AuditMethodAndStatus(
                        entry = entry,
                        blockedBadgeLabel = blockedBadgeLabel,
                        blockedBadgeBg = blockedBadgeBg,
                        monoMediumStyle = monoMediumStyle,
                        badgeTextStyle = badgeTextStyle,
                        statusColor = statusColor,
                        dangerColor = extended.danger
                    )
                }
                Text(
                    text = timestampText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = AuditMetaSpacing
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = AuditMetaSpacing,
                    modifier = Modifier.weight(1f)
                ) {
                    AuditMethodAndStatus(
                        entry = entry,
                        blockedBadgeLabel = blockedBadgeLabel,
                        blockedBadgeBg = blockedBadgeBg,
                        monoMediumStyle = monoMediumStyle,
                        badgeTextStyle = badgeTextStyle,
                        statusColor = statusColor,
                        dangerColor = extended.danger
                    )
                }
                Text(
                    text = timestampText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = entry.host,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = entry.sanitizedPath,
            style = monoCode,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = AuditMetricsSpacing,
            verticalArrangement = AuditMetricsVerticalSpacing
        ) {
            Text(
                text = bytesSummary,
                style = monoCode,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (entry.durationMs > 0L) {
                Text(
                    text = "${entry.durationMs} ${strings.auditDurationSuffix}",
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (!entry.errorNote.isNullOrBlank()) {
            Text(
                text = entry.errorNote,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.blocked) extended.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AuditMethodAndStatus(
    entry: NetworkAuditEntry,
    blockedBadgeLabel: String,
    blockedBadgeBg: Color,
    monoMediumStyle: TextStyle,
    badgeTextStyle: TextStyle,
    statusColor: Color,
    dangerColor: Color
) {
    Text(
        text = entry.method,
        style = monoMediumStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
    if (entry.blocked) {
        Box(
            modifier = Modifier
                .clip(BlockedBadgeShape)
                .background(blockedBadgeBg)
                .padding(horizontal = PharosSpacing.xs, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = blockedBadgeLabel,
                style = badgeTextStyle,
                color = dangerColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Text(
            text = if (entry.statusCode > 0) entry.statusCode.toString() else "—",
            style = monoMediumStyle,
            color = statusColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun resolveStatusColor(
    entry: NetworkAuditEntry,
    extended: PharosExtendedColors
): Color = when {
    entry.blocked -> extended.danger
    entry.statusCode in 200..299 -> extended.success
    entry.statusCode in 300..499 -> extended.warning
    entry.statusCode >= 500 -> extended.danger
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
