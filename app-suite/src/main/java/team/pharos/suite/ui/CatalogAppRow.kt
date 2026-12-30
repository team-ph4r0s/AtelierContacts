package team.pharos.suite.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.localizedSummary

internal const val CATALOG_TABULAR_NUMBERS = "tnum"
internal const val CATALOG_LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val AppIconSize = 48.dp
private val AppIconShape = RoundedCornerShape(12.dp)
private val AppAccentBarWidth = 3.dp
private val AppAccentBarHeight = 44.dp
private val AppAccentBarShape = RoundedCornerShape(2.dp)
private val BannerIconSize = 20.dp
private val RowControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val RowChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val RowPillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val RowHairlineThickness = 0.5.dp
private val ProgressHeight = 4.dp
private val ActionButtonContentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
private val RowOuterSpacing = Arrangement.spacedBy(PharosSpacing.sm)
private val RowTextSpacing = Arrangement.spacedBy(4.dp)
private val BannerInnerSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val BannerTextSpacing = Arrangement.spacedBy(2.dp)
private val PillFlowSpacing = Arrangement.spacedBy(PharosSpacing.xxs)
private val ProgressSpacing = Arrangement.spacedBy(PharosSpacing.xxs)
private val ProgressStartPadding = AppAccentBarWidth + PharosSpacing.xs

internal enum class CatalogPillTone {
    NEUTRAL,
    ACCENT,
    WARNING
}

internal data class CatalogRowPill(
    val label: String,
    val tone: CatalogPillTone
)

internal enum class CatalogActionKind {
    UPDATE,
    INSTALL,
    OPEN
}

@Composable
internal fun SelfUpdateBanner(
    hubState: SuiteAppItemState,
    isRu: Boolean,
    onBannerClick: () -> Unit,
    onUpdateClick: () -> Unit,
    onCancelClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= CATALOG_LARGE_FONT_SCALE_THRESHOLD
    val version = hubState.latestRelease?.versionName.orEmpty()
    val title = when {
        version.isNotBlank() && isRu -> "Обновить Pharos Suite до v$version"
        version.isNotBlank() -> "Update Pharos Suite to v$version"
        else -> stringResource(R.string.suite_updates_self_title)
    }
    val body = if (version.isNotBlank()) {
        stringResource(R.string.suite_updates_self_body, version)
    } else {
        stringResource(R.string.suite_app_suite_summary)
    }
    val isActive = hubState.installStage.isActive()
    val errorStage = (hubState.installStage as? InstallStage.Error)
        ?.takeIf { it.messageKey != InstallErrorKind.CANCELLED }
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val bannerBorder = remember(primaryColor) { BorderStroke(RowHairlineThickness, primaryColor.copy(alpha = 0.25f)) }
    val bodyColor = remember(onPrimaryContainer) { onPrimaryContainer.copy(alpha = 0.85f) }
    val progressTrackColor = remember(primaryColor) { primaryColor.copy(alpha = 0.22f) }
    val baseTitleSmall = MaterialTheme.typography.titleSmall
    val titleStyle = remember(baseTitleSmall) {
        baseTitleSmall.copy(fontFeatureSettings = CATALOG_TABULAR_NUMBERS)
    }

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clip(RowControlShape)
            .clickable(role = Role.Button, onClick = onBannerClick),
        shape = RowControlShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = onPrimaryContainer,
        border = bannerBorder,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(AppAccentBarWidth)
                    .fillMaxHeight()
                    .background(primaryColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
                verticalArrangement = BannerInnerSpacing
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(BannerIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = BannerTextSpacing
                    ) {
                        Text(
                            text = title,
                            style = titleStyle,
                            color = onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = bodyColor,
                            maxLines = if (isLargeFontScale) 4 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (errorStage != null) {
                            Text(
                                text = stringResource(installErrorTitleRes(errorStage.messageKey)),
                                style = MaterialTheme.typography.bodySmall,
                                color = PharosTheme.colors.danger,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!isActive && !isLargeFontScale) {
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        SelfUpdateActionButton(onClick = onUpdateClick)
                    }
                }
                if (!isActive && isLargeFontScale) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        SelfUpdateActionButton(onClick = onUpdateClick)
                    }
                }
                if (isActive) {
                    InlineInstallProgress(
                        stage = hubState.installStage,
                        onCancel = onCancelClick,
                        contentColor = onPrimaryContainer,
                        trackColor = progressTrackColor
                    )
                }
            }
        }
    }
}

@Composable
private fun SelfUpdateActionButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RowChipShape,
        contentPadding = ActionButtonContentPadding,
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Text(
            text = stringResource(R.string.suite_action_update),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogAppRow(
    item: SuiteAppItemState,
    isRu: Boolean,
    onRowClick: () -> Unit,
    onPrimaryAction: () -> Unit,
    onCancelInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= CATALOG_LARGE_FONT_SCALE_THRESHOLD
    val appAccent = remember(item.entry.accentHex) { Color(item.entry.accentHex) }
    val summary = remember(item.entry, isRu) { item.entry.localizedSummary(isRu) }
    val isInstalling = item.installStage.isActive()
    val hasWarningSignature = item.installed.isInstalled && !item.installed.isOfficialSignature
    val pills = remember(item, isRu) { buildCatalogRowPills(item = item, isRu = isRu) }
    val statusText = remember(item, isRu) { buildAppStatusText(item = item, isRu = isRu) }
    val statusColor = when {
        hasWarningSignature -> PharosTheme.colors.warning
        item.hasUpdate -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val baseBodySmall = MaterialTheme.typography.bodySmall
    val statusStyle = remember(baseBodySmall, item.hasUpdate, hasWarningSignature) {
        baseBodySmall.copy(
            fontFeatureSettings = CATALOG_TABULAR_NUMBERS,
            fontWeight = if (item.hasUpdate || hasWarningSignature) {
                FontWeight.Medium
            } else {
                FontWeight.Normal
            }
        )
    }
    val errorStage = item.installStage as? InstallStage.Error
    val visibleError = errorStage?.takeIf { it.messageKey != InstallErrorKind.CANCELLED }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClick = onRowClick)
            .padding(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md
            ),
        verticalArrangement = RowOuterSpacing
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .width(AppAccentBarWidth)
                    .height(AppAccentBarHeight)
                    .clip(AppAccentBarShape)
                    .background(appAccent)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Image(
                painter = painterResource(item.entry.iconResId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(AppIconSize)
                    .clip(AppIconShape)
                    .border(
                        width = RowHairlineThickness,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = AppIconShape
                    )
            )
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = RowTextSpacing
            ) {
                Text(
                    text = item.entry.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (isLargeFontScale) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLargeFontScale) 4 else 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (pills.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = PillFlowSpacing,
                        verticalArrangement = PillFlowSpacing
                    ) {
                        pills.forEach { pill ->
                            CatalogStatusPill(pill = pill)
                        }
                    }
                }
                Text(
                    text = statusText,
                    style = statusStyle,
                    color = statusColor,
                    maxLines = if (isLargeFontScale) 3 else 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (visibleError != null) {
                    Text(
                        text = stringResource(installErrorTitleRes(visibleError.messageKey)),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!isInstalling && !isLargeFontScale) {
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                CatalogActionButton(
                    item = item,
                    onClick = onPrimaryAction,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
        }

        if (isInstalling) {
            InlineInstallProgress(
                stage = item.installStage,
                onCancel = onCancelInstall,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = ProgressStartPadding)
            )
        } else if (isLargeFontScale) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = ProgressStartPadding),
                horizontalArrangement = Arrangement.End
            ) {
                CatalogActionButton(
                    item = item,
                    onClick = onPrimaryAction
                )
            }
        }
    }
}

@Composable
private fun CatalogStatusPill(
    pill: CatalogRowPill,
    modifier: Modifier = Modifier
) {
    val warningColor = PharosTheme.colors.warning
    val warningContainer = remember(warningColor) { warningColor.copy(alpha = 0.14f) }
    val containerColor = when (pill.tone) {
        CatalogPillTone.NEUTRAL -> PharosTheme.colors.surfaceSubtle
        CatalogPillTone.ACCENT -> PharosTheme.colors.accentSoft
        CatalogPillTone.WARNING -> warningContainer
    }
    val contentColor = when (pill.tone) {
        CatalogPillTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        CatalogPillTone.ACCENT -> PharosTheme.colors.accentInk
        CatalogPillTone.WARNING -> warningColor
    }
    Surface(
        modifier = modifier,
        shape = RowPillShape,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Text(
            text = pill.label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 3.dp)
        )
    }
}

@Composable
internal fun CatalogActionButton(
    item: SuiteAppItemState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val buttonModifier = modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    val hairlineColor = PharosTheme.colors.hairline
    val outlinedBorder = remember(hairlineColor) { BorderStroke(1.dp, hairlineColor) }

    when (resolveCatalogActionKind(item)) {
        CatalogActionKind.UPDATE -> Button(
            onClick = onClick,
            shape = RowChipShape,
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_update),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        CatalogActionKind.INSTALL -> FilledTonalButton(
            onClick = onClick,
            shape = RowChipShape,
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_install),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        CatalogActionKind.OPEN -> OutlinedButton(
            onClick = onClick,
            shape = RowChipShape,
            border = outlinedBorder,
            contentPadding = ActionButtonContentPadding,
            modifier = buttonModifier
        ) {
            Text(
                text = stringResource(R.string.suite_action_open),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun InlineInstallProgress(
    stage: InstallStage,
    onCancel: () -> Unit,
    contentColor: Color,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
    val stageLabel = installStageLabel(stage)
    val progressFraction = when (stage) {
        is InstallStage.Downloading -> computeDownloadProgressFraction(
            bytesRead = stage.bytesRead,
            totalBytes = stage.totalBytes
        )
        else -> null
    }
    val baseBodySmall = MaterialTheme.typography.bodySmall
    val labelStyle = remember(baseBodySmall) {
        baseBodySmall.copy(fontFeatureSettings = CATALOG_TABULAR_NUMBERS)
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = ProgressSpacing
        ) {
            Text(
                text = stageLabel,
                style = labelStyle,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (progressFraction != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ProgressHeight)
                        .clip(RowPillShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = trackColor,
                    strokeCap = StrokeCap.Round
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ProgressHeight)
                        .clip(RowPillShape),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = trackColor,
                    strokeCap = StrokeCap.Round
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.suite_action_cancel),
                tint = contentColor
            )
        }
    }
}

@Composable
private fun installStageLabel(stage: InstallStage): String = when (stage) {
    is InstallStage.Downloading -> {
        val percent = computeDownloadPercent(stage.bytesRead, stage.totalBytes)
        if (percent != null) {
            stringResource(R.string.suite_stage_downloading_percent, percent)
        } else {
            stringResource(R.string.suite_stage_downloading)
        }
    }
    InstallStage.VerifyingSha256 -> stringResource(R.string.suite_stage_verifying_sha256)
    InstallStage.VerifyingSignature -> stringResource(R.string.suite_stage_verifying_signature)
    InstallStage.Installing -> stringResource(R.string.suite_stage_installing)
    InstallStage.Installed -> stringResource(R.string.suite_stage_installed)
    InstallStage.Idle -> stringResource(R.string.suite_stage_idle)
    is InstallStage.Error -> stringResource(installErrorTitleRes(stage.messageKey))
}

private fun installErrorTitleRes(kind: InstallErrorKind): Int = when (kind) {
    InstallErrorKind.PERMISSION_REQUIRED -> R.string.suite_error_permission_title
    InstallErrorKind.MISSING_ASSET -> R.string.suite_error_manifest_title
    InstallErrorKind.MISSING_CHECKSUMS -> R.string.suite_error_manifest_title
    InstallErrorKind.HASH_MISMATCH -> R.string.suite_error_sha256_title
    InstallErrorKind.SIGNATURE_MISMATCH -> R.string.suite_error_signature_title
    InstallErrorKind.DOWNGRADE_REJECTED -> R.string.suite_error_package_mismatch_title
    InstallErrorKind.OFFLINE_HAS_INTERNET -> R.string.suite_error_package_mismatch_title
    InstallErrorKind.NETWORK_ERROR -> R.string.suite_error_network_title
    InstallErrorKind.BLOCKED_URL -> R.string.suite_error_host_blocked_title
    InstallErrorKind.INSTALL_FAILED -> R.string.suite_error_unknown
    InstallErrorKind.CANCELLED -> R.string.suite_stage_cancelled
}

internal fun InstallStage.isActive(): Boolean = when (this) {
    is InstallStage.Downloading,
    InstallStage.VerifyingSha256,
    InstallStage.VerifyingSignature,
    InstallStage.Installing -> true
    InstallStage.Idle,
    InstallStage.Installed,
    is InstallStage.Error -> false
}

internal fun resolveCatalogActionKind(item: SuiteAppItemState): CatalogActionKind = when {
    item.hasUpdate -> CatalogActionKind.UPDATE
    !item.installed.isInstalled -> CatalogActionKind.INSTALL
    else -> CatalogActionKind.OPEN
}

internal fun computeDownloadProgressFraction(bytesRead: Long, totalBytes: Long): Float? {
    if (totalBytes <= 0L) return null
    return (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

internal fun computeDownloadPercent(bytesRead: Long, totalBytes: Long): Int? {
    if (totalBytes <= 0L) return null
    return ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
}

internal fun buildCatalogRowPills(
    item: SuiteAppItemState,
    isRu: Boolean
): List<CatalogRowPill> = buildList {
    when {
        item.entry.isOfflineOnly -> add(
            CatalogRowPill(
                label = if (isRu) "Офлайн · 0 разрешений" else "Offline · 0 permissions",
                tone = CatalogPillTone.ACCENT
            )
        )
        item.installed.isInstalled -> when (item.installed.detectedEdition) {
            AppEdition.OFFLINE -> add(
                CatalogRowPill(
                    label = if (isRu) "Офлайн" else "Offline",
                    tone = CatalogPillTone.NEUTRAL
                )
            )
            AppEdition.STANDARD -> add(
                CatalogRowPill(
                    label = if (isRu) "Стандарт" else "Standard",
                    tone = CatalogPillTone.NEUTRAL
                )
            )
            null -> Unit
        }
    }

    if (item.installed.isInstalled && !item.installed.isOfficialSignature) {
        add(
            CatalogRowPill(
                label = if (isRu) "Другая подпись" else "Different signature",
                tone = CatalogPillTone.WARNING
            )
        )
    } else if (item.hasUpdate) {
        add(
            CatalogRowPill(
                label = if (isRu) "Обновление" else "Update",
                tone = CatalogPillTone.ACCENT
            )
        )
    }
}

internal fun buildAppStatusText(
    item: SuiteAppItemState,
    isRu: Boolean
): String {
    if (!item.installed.isInstalled) {
        val latest = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        val base = if (isRu) "Не установлено" else "Not installed"
        return if (latest != null) "$base · v$latest" else base
    }

    val currentVersion = item.installed.versionName?.takeIf { it.isNotBlank() }
    if (!item.installed.isOfficialSignature) {
        val installedLabel = if (isRu) "Установлено" else "Installed"
        val checkHint = if (isRu) "проверьте подпись" else "check signature"
        return buildStatusParts(installedLabel, currentVersion?.let { "v$it" }, checkHint)
    }

    if (item.hasUpdate) {
        val targetVersion = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        return when {
            currentVersion != null && targetVersion != null -> "v$currentVersion → v$targetVersion"
            targetVersion != null -> if (isRu) "Обновление до v$targetVersion" else "Update to v$targetVersion"
            else -> if (isRu) "Доступно обновление" else "Update available"
        }
    }

    val installedLabel = if (isRu) "Установлено" else "Installed"
    return buildStatusParts(installedLabel, currentVersion?.let { "v$it" })
}

private fun buildStatusParts(vararg parts: String?): String =
    parts.filterNotNull().filter { it.isNotBlank() }.joinToString(separator = " · ")
