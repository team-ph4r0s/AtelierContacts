package team.pharos.suite.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosScreenProtectionRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.suite.BuildConfig
import team.pharos.suite.R
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.security.SuiteDownloadClient
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.update.UpdateCheckInterval

private val TrailingIconSize = 20.dp
private val ActionIconSize = 18.dp
private val StatusDotSize = 8.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private val SegmentedItemHorizontalPadding = 2.dp
private val BadgeHorizontalPadding = 8.dp
private val BadgeVerticalPadding = 2.dp

private const val COPIED_FEEDBACK_MS = 1800L
private const val EXPAND_ANIMATION_MS = 200
private const val MAX_VISIBLE_AUDIT_ENTRIES = 50
private const val CERT_PAIRS_PER_LINE = 8
private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"
private const val SUPPORT_DOMAIN_PREFIX = "app."
private const val BYTES_PER_KIB = 1024.0
private const val BYTES_PER_MIB = BYTES_PER_KIB * 1024.0
private const val BYTES_PER_GIB = BYTES_PER_MIB * 1024.0

private val SUITE_ALLOWED_HOSTS: List<String> =
    listOf("api.github.com") + SuiteDownloadClient.ALLOWED_HOSTS.sorted()

private val UPDATE_INTERVAL_OPTIONS: List<UpdateCheckInterval> = listOf(
    UpdateCheckInterval.EVERY_7_DAYS,
    UpdateCheckInterval.EVERY_14_DAYS,
    UpdateCheckInterval.EVERY_21_DAYS,
    UpdateCheckInterval.EVERY_30_DAYS,
    UpdateCheckInterval.DISABLED
)

private fun suiteText(isRu: Boolean, ru: String, en: String): String = if (isRu) ru else en

@Composable
fun SuiteSettingsScreen(
    uiState: SuiteUiState,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    isRu: Boolean,
    onDefaultEditionChange: (AppEdition) -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onRefreshAuditLog: () -> Unit,
    onClearAuditLog: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val context = LocalContext.current
    var showClearAuditDialog by remember { mutableStateOf(false) }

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

        DownloadsAndUpdatesSection(
            isRu = isRu,
            uiState = uiState,
            onDefaultEditionChange = { edition ->
                haptics.tick()
                onDefaultEditionChange(edition)
            },
            onIntervalChange = { interval ->
                haptics.tick()
                onIntervalChange(interval)
            },
            onNotificationsChange = { enabled ->
                haptics.tick()
                onNotificationsChange(enabled)
            },
            onRequestInstallPermission = {
                haptics.tick()
                onRequestInstallPermission()
            },
            onClearCache = {
                haptics.tick()
                onClearCache()
            }
        )

        SecurityAndPrivacySection(
            isRu = isRu,
            context = context,
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange,
            auditEntries = uiState.auditEntries,
            onRefreshAuditLog = {
                haptics.tick()
                onRefreshAuditLog()
            },
            onRequestClearAuditLog = {
                haptics.tick()
                showClearAuditDialog = true
            }
        )

        SupportAndAboutSection(
            isRu = isRu,
            onOpenHelp = {
                haptics.tick()
                onOpenHelp()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            },
            onSupportClick = {
                haptics.tick()
                openExternalUrl(context, SupportLinks.DONATION_URL)
            }
        )
    }

    if (showClearAuditDialog) {
        AlertDialog(
            onDismissRequest = { showClearAuditDialog = false },
            title = {
                Text(
                    text = suiteText(isRu, "Очистить журнал сети?", "Clear network log?"),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = suiteText(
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
                    onClick = {
                        showClearAuditDialog = false
                        haptics.tick()
                        onClearAuditLog()
                    }
                ) {
                    Text(
                        text = suiteText(isRu, "Очистить", "Clear"),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAuditDialog = false }) {
                    Text(text = suiteText(isRu, "Отмена", "Cancel"))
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
    PharosGroupedSection(title = suiteText(isRu, "Оформление", "Appearance")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = suiteText(isRu, "Тема", "Theme"),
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
                title = suiteText(isRu, "Динамические цвета", "Dynamic color"),
                subtitle = suiteText(
                    isRu,
                    "Подстраивать оттенки под обои системы",
                    "Match system wallpaper palette"
                ),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = suiteText(isRu, "Тактильный отклик", "Haptic feedback"),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )
    }
}

@Composable
private fun DownloadsAndUpdatesSection(
    isRu: Boolean,
    uiState: SuiteUiState,
    onDefaultEditionChange: (AppEdition) -> Unit,
    onIntervalChange: (UpdateCheckInterval) -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onRequestInstallPermission: () -> Unit,
    onClearCache: () -> Unit
) {
    val formattedCacheSize = remember(uiState.cacheSizeBytes, isRu) {
        formatByteSize(uiState.cacheSizeBytes, isRu)
    }
    val hasCache = uiState.cacheSizeBytes > 0L

    PharosGroupedSection(title = suiteText(isRu, "Загрузки и обновления", "Downloads & updates")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = suiteText(isRu, "Редакция для новых установок", "Default edition"),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
            Text(
                text = suiteText(
                    isRu,
                    "Офлайн-приложения без интернета продолжают обновляться через PharosSuite.",
                    "Offline apps without internet still receive updates through PharosSuite."
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
            EditionSegmentedSelector(
                selected = uiState.defaultEdition,
                onSelect = onDefaultEditionChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        IntervalDropdownRow(
            isRu = isRu,
            selectedInterval = uiState.updateInterval,
            onSelect = onIntervalChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = suiteText(isRu, "Уведомления об обновлениях", "Update notifications"),
            subtitle = suiteText(
                isRu,
                "Сообщать, когда найдены проверенные релизы",
                "Notify when verified releases are available"
            ),
            checked = uiState.notificationsEnabled,
            onCheckedChange = onNotificationsChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        InstallPermissionRow(
            isRu = isRu,
            granted = uiState.canInstallPackages,
            onClick = onRequestInstallPermission
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteText(isRu, "Кэш загруженных APK", "Downloaded APK cache"),
            subtitle = if (hasCache) {
                suiteText(
                    isRu,
                    "Занято: $formattedCacheSize",
                    "Using $formattedCacheSize"
                )
            } else {
                suiteText(isRu, "Временные файлы отсутствуют", "No cached installer files")
            },
            meta = if (hasCache) null else formattedCacheSize,
            trailing = if (hasCache) {
                {
                    TextButton(
                        onClick = onClearCache,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = suiteText(isRu, "Очистить", "Clear"),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 1
                        )
                    }
                }
            } else {
                null
            }
        )
    }
}

@Composable
private fun SecurityAndPrivacySection(
    isRu: Boolean,
    context: Context,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    auditEntries: List<NetworkAuditEntry>,
    onRefreshAuditLog: () -> Unit,
    onRequestClearAuditLog: () -> Unit
) {
    var auditExpanded by rememberSaveable { mutableStateOf(false) }

    PharosGroupedSection(title = suiteText(isRu, "Безопасность и приватность", "Security & privacy")) {
        PharosScreenProtectionRow(
            enabled = screenProtectionEnabled,
            onCheckedChange = onScreenProtectionChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PinnedCertificateRow(
            isRu = isRu,
            context = context,
            title = stringResource(R.string.suite_settings_pinned_cert_pharos),
            clipboardLabel = suiteText(isRu, "SHA-256 сертификата Pharos", "Pharos certificate SHA-256"),
            formattedFingerprint = OFFICIAL_CERT_SHA256_FORMATTED
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PinnedCertificateRow(
            isRu = isRu,
            context = context,
            title = stringResource(R.string.suite_settings_pinned_cert_arca),
            clipboardLabel = suiteText(isRu, "SHA-256 сертификата Arca", "Arca certificate SHA-256"),
            formattedFingerprint = ARCA_OFFICIAL_CERT_SHA256_FORMATTED
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        AllowedHostsRow(isRu = isRu)

        PharosInsetDivider(startIndent = PharosSpacing.md)
        ExpandableAuditLogSection(
            isRu = isRu,
            entries = auditEntries,
            expanded = auditExpanded,
            onToggle = { auditExpanded = !auditExpanded },
            onRefresh = onRefreshAuditLog,
            onClear = onRequestClearAuditLog
        )
    }
}

@Composable
private fun PinnedCertificateRow(
    isRu: Boolean,
    context: Context,
    title: String,
    clipboardLabel: String,
    formattedFingerprint: String
) {
    var copied by remember { mutableStateOf(false) }
    val formattedLines = remember(formattedFingerprint) { formatFingerprintLines(formattedFingerprint) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) {
                copyTextToClipboard(
                    context = context,
                    label = clipboardLabel,
                    text = formattedFingerprint
                )
                copied = true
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
                    maxLines = 2
                )
                Text(
                    text = suiteText(
                        isRu,
                        "Нажмите, чтобы скопировать отпечаток ключа",
                        "Tap to copy the pinned release key fingerprint"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = if (copied) {
                        suiteText(isRu, "Скопировано", "Copied")
                    } else {
                        suiteText(isRu, "Копировать", "Copy")
                    },
                    tint = if (copied) {
                        PharosTheme.colors.success
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(ActionIconSize)
                )
                if (copied) {
                    Text(
                        text = suiteText(isRu, "Скопировано", "Copied"),
                        style = MaterialTheme.typography.labelMedium,
                        color = PharosTheme.colors.success,
                        maxLines = 1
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
            text = suiteText(isRu, "Разрешённые хосты", "Allowed hosts"),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
        Text(
            text = suiteText(
                isRu,
                "Запросы и перенаправления на любые другие адреса блокируются.",
                "Requests and redirects to any other domain are blocked."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
        Spacer(modifier = Modifier.size(PharosSpacing.xxs))
        SUITE_ALLOWED_HOSTS.forEach { host ->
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
    entries: List<NetworkAuditEntry>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit
) {
    val sortedEntries = remember(entries) {
        entries.sortedByDescending { it.timestampMillis }
    }
    val blockedCount = remember(sortedEntries) {
        sortedEntries.count { it.blocked }
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS),
        label = "auditLogChevron"
    )
    val stateLabel = if (expanded) {
        suiteText(isRu, "Развёрнуто", "Expanded")
    } else {
        suiteText(isRu, "Свёрнуто", "Collapsed")
    }
    val summaryText = when {
        sortedEntries.isEmpty() -> suiteText(isRu, "0 записей", "0 entries")
        blockedCount > 0 -> suiteText(
            isRu,
            "${sortedEntries.size} · заблок.: $blockedCount",
            "${sortedEntries.size} · blocked: $blockedCount"
        )
        else -> sortedEntries.size.toString()
    }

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
                    text = suiteText(isRu, "Журнал сетевых запросов", "Network request log"),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2
                )
                Text(
                    text = suiteText(
                        isRu,
                        "Путь, код ответа, объём и блокировки (без токенов)",
                        "Path, status, bytes, and blocked requests (no tokens)"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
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
                maxLines = 1
            )

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(TrailingIconSize)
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
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = suiteText(isRu, "Обновить", "Refresh"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    TextButton(
                        onClick = onClear,
                        enabled = sortedEntries.isNotEmpty(),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = suiteText(isRu, "Очистить", "Clear"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                if (sortedEntries.isEmpty()) {
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    Text(
                        text = suiteText(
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
                    val visibleEntries = sortedEntries.take(MAX_VISIBLE_AUDIT_ENTRIES)
                    visibleEntries.forEach { entry ->
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                        AuditLogEntryRow(isRu = isRu, entry = entry)
                    }
                    if (sortedEntries.size > visibleEntries.size) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                        Text(
                            text = suiteText(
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
    entry: NetworkAuditEntry
) {
    val extendedColors = PharosTheme.colors
    val statusText = when {
        entry.blocked -> suiteText(isRu, "Заблок.", "Blocked")
        entry.statusCode > 0 -> entry.statusCode.toString()
        else -> suiteText(isRu, "Ошибка", "Error")
    }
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
    val timestamp = remember(entry.timestampMillis, isRu) {
        formatAuditTimestamp(entry.timestampMillis, isRu)
    }
    val bytesText = remember(entry.responseBytes, isRu) {
        formatByteSize(entry.responseBytes, isRu)
    }
    val metaLine = buildString {
        append(timestamp)
        append(" · ")
        append(bytesText)
        if (entry.durationMs > 0L) {
            append(" · ")
            append(entry.durationMs)
            append(if (isRu) " мс" else " ms")
        }
    }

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
                maxLines = 1,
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
            maxLines = 2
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

@Composable
private fun SupportAndAboutSection(
    isRu: Boolean,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onSupportClick: () -> Unit
) {
    val supportHost = remember {
        SupportLinks.DONATION_URL
            .toUri()
            .host
            ?.removePrefix(SUPPORT_DOMAIN_PREFIX)
            ?.takeIf(String::isNotBlank)
            ?: SUPPORT_DOMAIN_FALLBACK
    }
    val flavorLabel = remember {
        BuildConfig.FLAVOR.ifBlank { "standard" }
    }

    PharosGroupedSection(title = suiteText(isRu, "Поддержка и о приложении", "Support & about")) {
        PharosListRow(
            title = suiteText(isRu, "Справка и руководство", "Help & guide"),
            subtitle = suiteText(
                isRu,
                "Редакции, обновления офлайн-версий и проверка APK",
                "Editions, offline updates, and APK verification"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenHelp
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteText(isRu, "Поддержать Pharos Team", "Support Pharos Team"),
            subtitle = suiteText(
                isRu,
                "Добровольно. Приложения остаются бесплатными.",
                "Voluntary. All apps remain free and open."
            ),
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ActionIconSize)
                )
            },
            onClick = onSupportClick
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteText(isRu, "О приложении и лицензия", "About & license"),
            subtitle = suiteText(
                isRu,
                "Исходный код, приватность и условия",
                "Source code, privacy, and license terms"
            ),
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = suiteText(isRu, "Версия", "Version"),
            meta = "${BuildConfig.VERSION_NAME} · $flavorLabel"
        )
    }
}

@Composable
private fun InstallPermissionRow(
    isRu: Boolean,
    granted: Boolean,
    onClick: () -> Unit
) {
    val statusColor = if (granted) PharosTheme.colors.success else PharosTheme.colors.warning
    val statusLabel = if (granted) {
        suiteText(isRu, "Разрешено", "Allowed")
    } else {
        suiteText(isRu, "Требуется", "Required")
    }

    PharosListRow(
        title = suiteText(isRu, "Установка приложений (APK)", "Install unknown apps"),
        subtitle = if (granted) {
            suiteText(
                isRu,
                "Android разрешает передачу проверенных APK",
                "Android allows handing off verified APKs"
            )
        } else {
            suiteText(
                isRu,
                "Нажмите, чтобы разрешить установку обновлений",
                "Tap to allow installing verified updates"
            )
        },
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
                    maxLines = 1
                )
                if (!granted) {
                    RowChevronIcon()
                }
            }
        },
        onClick = onClick
    )
}

@Composable
private fun IntervalDropdownRow(
    isRu: Boolean,
    selectedInterval: UpdateCheckInterval,
    onSelect: (UpdateCheckInterval) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = suiteText(isRu, "Интервал проверки", "Check interval"),
            subtitle = suiteText(
                isRu,
                "Фоновая проверка релизов GitHub",
                "Background GitHub release checks"
            ),
            meta = intervalLabel(selectedInterval, isRu),
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(TrailingIconSize)
                )
            },
            onClick = { expanded = true }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            UPDATE_INTERVAL_OPTIONS.forEach { option ->
                val isSelected = option == selectedInterval
                DropdownMenuItem(
                    text = {
                        Text(
                            text = intervalLabel(option, isRu),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

private fun intervalLabel(interval: UpdateCheckInterval, isRu: Boolean): String = when (interval) {
    UpdateCheckInterval.EVERY_7_DAYS -> suiteText(isRu, "Раз в 7 дней", "Every 7 days")
    UpdateCheckInterval.EVERY_14_DAYS -> suiteText(isRu, "Раз в 14 дней", "Every 14 days")
    UpdateCheckInterval.EVERY_21_DAYS -> suiteText(isRu, "Раз в 21 день", "Every 21 days")
    UpdateCheckInterval.EVERY_30_DAYS -> suiteText(isRu, "Раз в 30 дней", "Every 30 days")
    UpdateCheckInterval.DISABLED -> suiteText(isRu, "Выключено", "Off")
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
                onCheckedChange = null
            )
        },
        modifier = Modifier.toggleable(
            value = checked,
            role = Role.Switch,
            onValueChange = onCheckedChange
        )
    )
}

@Composable
private fun ThemeModeSegmentedSelector(
    isRu: Boolean,
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val options = remember(isRu) {
        listOf(
            PharosThemeMode.SYSTEM to suiteText(isRu, "Системная", "System"),
            PharosThemeMode.LIGHT to suiteText(isRu, "Светлая", "Light"),
            PharosThemeMode.DARK to suiteText(isRu, "Тёмная", "Dark"),
            PharosThemeMode.AMOLED to "AMOLED"
        )
    }

    SegmentedControl(
        options = options,
        selected = selected,
        onSelect = onSelect
    )
}

@Composable
private fun EditionSegmentedSelector(
    selected: AppEdition,
    onSelect: (AppEdition) -> Unit
) {
    val options = remember {
        listOf(
            AppEdition.OFFLINE to "Offline",
            AppEdition.STANDARD to "Standard"
        )
    }

    SegmentedControl(
        options = options,
        selected = selected,
        onSelect = onSelect
    )
}

@Composable
private fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(SegmentedTrackPadding),
        horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(value) }
                    )
                    .padding(
                        horizontal = SegmentedItemHorizontalPadding,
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
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}

private fun formatFingerprintLines(formattedHex: String): String {
    val parts = formattedHex.split(':')
    if (parts.size <= CERT_PAIRS_PER_LINE) return formattedHex
    return parts.chunked(CERT_PAIRS_PER_LINE).joinToString(separator = "\n") { chunk ->
        chunk.joinToString(separator = ":")
    }
}

private fun formatByteSize(bytes: Long, isRu: Boolean): String {
    val safe = bytes.coerceAtLeast(0L)
    val locale = if (isRu) Locale.forLanguageTag("ru") else Locale.US
    return when {
        safe >= BYTES_PER_GIB -> String.format(locale, "%.2f %s", safe / BYTES_PER_GIB, if (isRu) "ГБ" else "GB")
        safe >= BYTES_PER_MIB -> String.format(locale, "%.1f %s", safe / BYTES_PER_MIB, if (isRu) "МБ" else "MB")
        safe >= BYTES_PER_KIB -> String.format(locale, "%.1f %s", safe / BYTES_PER_KIB, if (isRu) "КБ" else "KB")
        else -> "$safe ${if (isRu) "Б" else "B"}"
    }
}

private fun formatAuditTimestamp(timestampMillis: Long, isRu: Boolean): String {
    if (timestampMillis <= 0L) return "—"
    val locale = if (isRu) Locale.forLanguageTag("ru") else Locale.US
    val pattern = if (isRu) "dd.MM HH:mm:ss" else "MM/dd HH:mm:ss"
    return SimpleDateFormat(pattern, locale).format(Date(timestampMillis))
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
