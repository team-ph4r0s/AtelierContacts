package team.pharos.suite.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosScreenProtectionRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.suite.R
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.security.SuiteDownloadClient
import team.pharos.sync.network.NetworkAuditEntry

private val StatusDotSize = 8.dp
private val BadgeHorizontalPadding = 8.dp
private val BadgeVerticalPadding = 2.dp

private const val COPIED_FEEDBACK_MS = 1800L
private const val EXPAND_ANIMATION_MS = 200
internal const val SUITE_SETTINGS_MAX_VISIBLE_AUDIT_ENTRIES: Int = 50
internal const val SUITE_SETTINGS_CERT_PAIRS_PER_LINE: Int = 8

internal val SUITE_SETTINGS_ALLOWED_HOSTS: List<String> =
    listOf("api.github.com") + SuiteDownloadClient.ALLOWED_HOSTS.sorted()

internal fun suiteSettingsFormatFingerprintLines(
    formattedHex: String,
    pairsPerLine: Int = SUITE_SETTINGS_CERT_PAIRS_PER_LINE
): String {
    val cleanPairsPerLine = pairsPerLine.coerceAtLeast(1)
    val parts = formattedHex.split(':')
    if (parts.size <= cleanPairsPerLine) return formattedHex
    return parts.chunked(cleanPairsPerLine).joinToString(separator = "\n") { chunk ->
        chunk.joinToString(separator = ":")
    }
}

internal fun suiteSettingsSortAuditEntries(entries: List<NetworkAuditEntry>): List<NetworkAuditEntry> =
    entries.sortedByDescending { it.timestampMillis }

internal fun suiteSettingsAuditSummary(
    totalCount: Int,
    blockedCount: Int,
    isRu: Boolean = suiteSettingsIsRussianLocale()
): String {
    val safeTotal = totalCount.coerceAtLeast(0)
    val safeBlocked = blockedCount.coerceIn(0, safeTotal)
    return when {
        safeTotal == 0 -> suiteSettingsText(isRu, "0 записей", "0 entries")
        safeBlocked > 0 -> suiteSettingsText(
            isRu,
            "$safeTotal · заблок.: $safeBlocked",
            "$safeTotal · blocked: $safeBlocked"
        )
        else -> safeTotal.toString()
    }
}

internal fun suiteSettingsAuditStatusLabel(
    entry: NetworkAuditEntry,
    isRu: Boolean = suiteSettingsIsRussianLocale()
): String = when {
    entry.blocked -> suiteSettingsText(isRu, "Заблок.", "Blocked")
    entry.statusCode > 0 -> entry.statusCode.toString()
    else -> suiteSettingsText(isRu, "Ошибка", "Error")
}

internal fun suiteSettingsFormatAuditTimestamp(
    timestampMillis: Long,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault()
): String {
    if (timestampMillis <= 0L) return "—"
    val pattern = if (suiteSettingsIsRussianLocale(locale)) "dd.MM HH:mm:ss" else "MM/dd HH:mm:ss"
    val formatter = DateTimeFormatter.ofPattern(pattern, locale)
    return Instant.ofEpochMilli(timestampMillis).atZone(zoneId).format(formatter)
}

internal fun suiteSettingsFormatAuditMetaLine(
    timestampText: String,
    bytesText: String,
    durationMs: Long,
    isRu: Boolean = suiteSettingsIsRussianLocale()
): String = buildString {
    append(timestampText)
    append(" · ")
    append(bytesText)
    if (durationMs > 0L) {
        append(" · ")
        append(durationMs)
        append(if (isRu) " мс" else " ms")
    }
}

@Composable
internal fun SuiteSecurityAndPrivacySection(
    isRu: Boolean,
    formattingLocale: Locale,
    context: Context,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    auditEntries: List<NetworkAuditEntry>,
    onRefreshAuditLog: () -> Unit,
    onRequestClearAuditLog: () -> Unit
) {
    var auditExpanded by rememberSaveable { mutableStateOf(false) }

    PharosGroupedSection(title = suiteSettingsText(isRu, "Безопасность и приватность", "Security & privacy")) {
        PharosScreenProtectionRow(
            enabled = screenProtectionEnabled,
            onCheckedChange = onScreenProtectionChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PinnedCertificateRow(
            isRu = isRu,
            context = context,
            title = stringResource(R.string.suite_settings_pinned_cert_pharos),
            clipboardLabel = suiteSettingsText(
                isRu,
                "Отпечаток ключа подписи Pharos",
                "Pharos signing key fingerprint"
            ),
            formattedFingerprint = OFFICIAL_CERT_SHA256_FORMATTED
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PinnedCertificateRow(
            isRu = isRu,
            context = context,
            title = stringResource(R.string.suite_settings_pinned_cert_arca),
            clipboardLabel = suiteSettingsText(
                isRu,
                "Отпечаток ключа подписи Arca",
                "Arca signing key fingerprint"
            ),
            formattedFingerprint = ARCA_OFFICIAL_CERT_SHA256_FORMATTED
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        AllowedHostsRow(isRu = isRu)

        PharosInsetDivider(startIndent = PharosSpacing.md)
        ExpandableAuditLogSection(
            isRu = isRu,
            formattingLocale = formattingLocale,
            entries = auditEntries,
            expanded = auditExpanded,
            onToggle = { auditExpanded = !auditExpanded },
            onRefresh = onRefreshAuditLog,
            onClear = onRequestClearAuditLog
        )
    }
}

@Composable
internal fun SuiteInstallPermissionRow(
    isRu: Boolean,
    granted: Boolean,
    onClick: () -> Unit
) {
    val statusColor = if (granted) PharosTheme.colors.success else PharosTheme.colors.warning
    val statusLabel = if (granted) {
        suiteSettingsText(isRu, "Разрешено", "Allowed")
    } else {
        suiteSettingsText(isRu, "Требуется", "Required")
    }

    PharosListRow(
        title = suiteSettingsText(isRu, "Установка приложений", "Install apps"),
        subtitle = if (granted) {
            suiteSettingsText(
                isRu,
                "Android разрешает установку проверенных файлов",
                "Android allows installing verified app files"
            )
        } else {
            suiteSettingsText(
                isRu,
                "Нажмите, чтобы разрешить установку проверенных обновлений",
                "Tap to allow installing verified updates"
            )
        },
        subtitleMaxLines = 6,
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Box(
                    modifier = Modifier
                        .size(StatusDotSize)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = statusColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!granted) {
                    SuiteRowChevronIcon()
                }
            }
        },
        onClick = onClick
    )
}

@Composable
internal fun SuiteClearAuditLogDialog(
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = suiteSettingsText(isRu, "Очистить журнал сети?", "Clear network log?"),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = suiteSettingsText(
                    isRu,
                    "Записи о прошлых запросах будут удалены с устройства. Настройки безопасности не изменятся.",
                    "Recorded request history will be removed from this device. Security settings will not change."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = suiteSettingsText(isRu, "Очистить", "Clear"),
                    color = PharosTheme.colors.danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = suiteSettingsText(isRu, "Отмена", "Cancel"),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun PinnedCertificateRow(
    isRu: Boolean,
    context: Context,
    title: String,
    clipboardLabel: String,
    formattedFingerprint: String
) {
    val haptics = rememberPharosHaptics()
    var copied by remember { mutableStateOf(false) }
    val formattedLines = remember(formattedFingerprint) {
        suiteSettingsFormatFingerprintLines(formattedFingerprint)
    }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(role = Role.Button) {
                if (copyTextToClipboard(context, clipboardLabel, formattedFingerprint)) {
                    haptics.tick()
                    copied = true
                }
            }
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = suiteSettingsText(
                        isRu,
                        "Целостность и подпись файла сверяются с этим ключом перед установкой. Нажмите, чтобы скопировать.",
                        "File integrity and signature are verified against this key before install. Tap to copy."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = if (copied) {
                        suiteSettingsText(isRu, "Скопировано", "Copied")
                    } else {
                        suiteSettingsText(isRu, "Копировать", "Copy")
                    },
                    tint = if (copied) {
                        PharosTheme.colors.success
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(SuiteSettingsActionIconSize)
                )
                if (copied) {
                    Text(
                        text = suiteSettingsText(isRu, "Скопировано", "Copied"),
                        style = MaterialTheme.typography.labelMedium,
                        color = PharosTheme.colors.success,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Text(
            text = formattedLines,
            style = PharosTextStyles.monoCode,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .background(PharosTheme.colors.surfaceSubtle)
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
        )
    }
}

@Composable
private fun AllowedHostsRow(isRu: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = suiteSettingsText(isRu, "Разрешённые адреса", "Allowed hosts"),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = suiteSettingsText(
                isRu,
                "Запросы и перенаправления на любые другие адреса блокируются.",
                "Requests and redirects to any other domain are blocked."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.size(PharosSpacing.xxs))
        SUITE_SETTINGS_ALLOWED_HOSTS.forEach { host ->
            Text(
                text = host,
                style = PharosTextStyles.monoCode,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun ExpandableAuditLogSection(
    isRu: Boolean,
    formattingLocale: Locale,
    entries: List<NetworkAuditEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit
) {
    val sortedEntries = remember(entries) { suiteSettingsSortAuditEntries(entries) }
    val blockedCount = remember(sortedEntries) { sortedEntries.count { it.blocked } }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS),
        label = "auditLogChevron"
    )
    val stateLabel = if (expanded) {
        suiteSettingsText(isRu, "Развёрнуто", "Expanded")
    } else {
        suiteSettingsText(isRu, "Свёрнуто", "Collapsed")
    }
    val summaryText = suiteSettingsAuditSummary(sortedEntries.size, blockedCount, isRu)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { stateDescription = stateLabel }
                .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = suiteSettingsText(isRu, "Журнал сетевых запросов", "Network request log"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = suiteSettingsText(
                        isRu,
                        "Путь, код ответа, объём и блокировки без токенов",
                        "Path, status, size, and blocked requests without tokens"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = summaryText,
                style = PharosTextStyles.tabularNumberCaption,
                color = if (blockedCount > 0) {
                    PharosTheme.colors.danger
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(SuiteSettingsTrailingIconSize)
                    .rotate(chevronRotation)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(EXPAND_ANIMATION_MS)) + fadeIn(tween(EXPAND_ANIMATION_MS)),
            exit = shrinkVertically(tween(EXPAND_ANIMATION_MS)) + fadeOut(tween(EXPAND_ANIMATION_MS))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onRefresh,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(SuiteSettingsActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = suiteSettingsText(isRu, "Обновить", "Refresh"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    TextButton(
                        onClick = onClear,
                        enabled = sortedEntries.isNotEmpty(),
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(SuiteSettingsActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = suiteSettingsText(isRu, "Очистить", "Clear"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (sortedEntries.isEmpty()) {
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    Text(
                        text = suiteSettingsText(
                            isRu,
                            "Сетевые запросы пока не выполнялись.",
                            "No network requests recorded yet."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md)
                    )
                } else {
                    val visibleEntries = sortedEntries.take(SUITE_SETTINGS_MAX_VISIBLE_AUDIT_ENTRIES)
                    visibleEntries.forEach { entry ->
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                        AuditLogEntryRow(
                            isRu = isRu,
                            formattingLocale = formattingLocale,
                            entry = entry
                        )
                    }
                    if (sortedEntries.size > visibleEntries.size) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                        Text(
                            text = suiteSettingsText(
                                isRu,
                                "Показаны последние ${visibleEntries.size} из ${sortedEntries.size} записей.",
                                "Showing latest ${visibleEntries.size} of ${sortedEntries.size} entries."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditLogEntryRow(
    isRu: Boolean,
    formattingLocale: Locale,
    entry: NetworkAuditEntry
) {
    val extendedColors = PharosTheme.colors
    val statusText = suiteSettingsAuditStatusLabel(entry, isRu)
    val statusColor = when {
        entry.blocked -> extendedColors.danger
        entry.statusCode in 200..299 -> extendedColors.success
        entry.statusCode in 300..399 -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> extendedColors.warning
    }
    val statusContainer = when {
        entry.blocked -> extendedColors.danger.copy(alpha = 0.12f)
        entry.statusCode in 200..299 -> extendedColors.success.copy(alpha = 0.12f)
        entry.statusCode in 300..399 -> extendedColors.surfaceSubtle
        else -> extendedColors.warning.copy(alpha = 0.12f)
    }
    val zoneId = ZoneId.systemDefault()
    val timestamp = remember(entry.timestampMillis, formattingLocale, zoneId) {
        suiteSettingsFormatAuditTimestamp(entry.timestampMillis, formattingLocale, zoneId)
    }
    val bytesText = remember(entry.responseBytes, formattingLocale) {
        suiteSettingsFormatByteSize(entry.responseBytes, formattingLocale)
    }
    val metaLine = suiteSettingsFormatAuditMetaLine(timestamp, bytesText, entry.durationMs, isRu)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = "${entry.method} ${entry.host}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = statusColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(statusContainer)
                    .padding(horizontal = BadgeHorizontalPadding, vertical = BadgeVerticalPadding)
            )
        }

        Text(
            text = entry.sanitizedPath,
            style = PharosTextStyles.monoCode,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = metaLine,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        val errorNote = entry.errorNote
        if (!errorNote.isNullOrBlank()) {
            Text(
                text = errorNote,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.blocked) extendedColors.danger else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String): Boolean =
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        true
    }.getOrDefault(false)
