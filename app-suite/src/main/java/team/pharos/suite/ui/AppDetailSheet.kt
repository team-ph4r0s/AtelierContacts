package team.pharos.suite.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.util.Locale
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256
import team.pharos.sync.update.GitHubReleaseInfo

private val AppIconSize = 56.dp
private val AppIconCorner = 14.dp
private val HairlineWidth = 0.5.dp
private val AccentUnderlineWidth = 44.dp
private val AccentUnderlineHeight = 3.dp
private val CalloutAccentBarWidth = 3.dp
private val BulletDotSize = 5.dp
private val StepIndicatorSize = 18.dp
private val StepStrokeWidth = 2.dp
private val ProgressTrackHeight = 6.dp
private val ContentMaxWidth = 720.dp
private val ActionIconSize = 18.dp
private val InfoIconSize = 20.dp
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private const val BYTES_PER_KB = 1024.0
private const val BYTES_PER_MB = 1024.0 * 1024.0

/**
 * Full-screen detail overlay for inspecting a Pharos Suite app, choosing its edition,
 * reviewing release notes natively, and tracking verified download and installation stages.
 */
@Composable
fun AppDetailSheet(
    item: SuiteAppItemState,
    canInstallPackages: Boolean,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onSelectEdition: (AppEdition) -> Unit,
    onInstallOrUpdate: (AppEdition) -> Unit,
    onCancelInstall: () -> Unit,
    onLaunchApp: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    onOpenGitHub: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val targetEdition = item.entry.normalizeEdition(item.selectedEdition)
    val selectedAsset = item.assetForEdition(targetEdition)
    val isSwitchingEdition = item.entry.supportsOfflineEdition &&
        item.entry.supportsStandardEdition &&
        item.installed.isInstalled &&
        item.installed.detectedEdition != null &&
        item.installed.detectedEdition != targetEdition

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Scaffold(
            topBar = {
                PharosTopBar(
                    title = item.entry.displayName,
                    onBack = onDismiss,
                    backContentDescription = stringResource(R.string.suite_action_back),
                    showBottomHairline = true
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .windowInsetsPadding(
                        WindowInsets.systemBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal)
                    ),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = ContentMaxWidth)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = PharosSpacing.screenHorizontal)
                        .padding(top = PharosSpacing.lg, bottom = PharosSpacing.xxl)
                        .navigationBarsPadding(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
                ) {
                    DetailHeaderSection(item = item, isRu = isRu)
                    if (item.entry.isOfflineOnly) {
                        OfflineOnlyEditionSection(
                            item = item,
                            isRu = isRu
                        )
                    } else if (item.entry.supportsOfflineEdition) {
                        EditionSelectorSection(
                            item = item,
                            isRu = isRu,
                            isSwitchingEdition = isSwitchingEdition,
                            onSelectEdition = onSelectEdition
                        )
                    }
                    if (!canInstallPackages) {
                        InstallPermissionNotice(isRu = isRu, onRequestInstallPermission = onRequestInstallPermission)
                    }
                    ActionAndPipelineSection(
                        item = item,
                        targetEdition = targetEdition,
                        selectedAssetSize = selectedAsset?.sizeBytes,
                        hasDownloadAsset = item.latestRelease != null && selectedAsset != null,
                        isSwitchingEdition = isSwitchingEdition,
                        isRu = isRu,
                        onInstallOrUpdate = onInstallOrUpdate,
                        onCancelInstall = onCancelInstall,
                        onLaunchApp = onLaunchApp,
                        onRequestInstallPermission = onRequestInstallPermission
                    )
                    HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)
                    ChangelogSection(
                        release = item.latestRelease,
                        fallbackReleasesUrl = item.entry.releasesUrl(),
                        isRu = isRu,
                        onOpenGitHub = onOpenGitHub
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailHeaderSection(item: SuiteAppItemState, isRu: Boolean) {
    val iconBitmap = rememberAppIconBitmap(item.entry.iconResId)
    val accentColor = remember(item.entry.accentHex) { Color(item.entry.accentHex) }
    val summary = if (isRu) item.entry.summaryRu else item.entry.summaryEn
    val highlights = if (isRu) item.entry.highlightsRu else item.entry.highlightsEn

    val installedText = if (item.installed.isInstalled) {
        val version = formatVersionLabel(item.installed.versionName)
        val editionPart = item.installed.detectedEdition
            ?.takeIf { item.entry.supportsOfflineEdition }
            ?.let { " (${editionLabel(it)})" }
            .orEmpty()
        "${stringResource(R.string.suite_detail_installed_version)}: $version$editionPart"
    } else {
        stringResource(R.string.suite_status_not_installed)
    }
    val availableText = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        ?.let { "${stringResource(R.string.suite_detail_latest_version)}: ${formatVersionLabel(it)}" }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(AppIconSize)
                    .clip(RoundedCornerShape(AppIconCorner))
                    .border(HairlineWidth, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(AppIconCorner))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = item.entry.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.entry.displayName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = item.entry.packageId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .width(AccentUnderlineWidth)
                .height(AccentUnderlineHeight)
                .clip(CircleShape)
                .background(accentColor)
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = installedText,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
            if (availableText != null) {
                Text("·", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = availableText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                    color = if (item.hasUpdate) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }

        if (item.installed.isInstalled && !item.installed.isOfficialSignature) {
            Text(
                text = if (isRu) {
                    "Установленная копия подписана другим ключом. Перед переходом сохраните данные."
                } else {
                    "The installed copy uses a different signing key. Back up your data before replacing it."
                },
                style = MaterialTheme.typography.bodySmall,
                color = PharosTheme.colors.warning,
                maxLines = 3
            )
        }

        Text(text = summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            highlights.take(3).forEach { BulletLine(text = it) }
        }
    }
}

@Composable
private fun OfflineOnlyEditionSection(
    item: SuiteAppItemState,
    isRu: Boolean
) {
    val offlineSize = item.offlineAsset?.sizeBytes?.takeIf { it > 0L }?.let { formatSizeBytes(it, isRu) }
    val showCustomPinnedCert = item.entry.pinnedCertSha256 != OFFICIAL_CERT_SHA256

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Text(
            text = stringResource(R.string.suite_detail_edition_title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )

        DetailCardSurface {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = stringResource(R.string.suite_detail_offline_only_note),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    modifier = Modifier.weight(1f)
                )
                if (offlineSize != null) {
                    Text(
                        text = offlineSize,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = stringResource(R.string.suite_detail_offline_only_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showCustomPinnedCert) {
                PharosInsetDivider()
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                    Text(
                        text = stringResource(R.string.suite_detail_pinned_cert_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatDetailFingerprintLines(item.entry.pinnedCertSha256Formatted),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        OfflineUpdatesCallout()
    }
}

private fun formatDetailFingerprintLines(formattedHex: String): String {
    val parts = formattedHex.split(':')
    if (parts.size <= 8) return formattedHex
    return parts.chunked(8).joinToString(separator = "\n") { chunk ->
        chunk.joinToString(separator = ":")
    }
}

@Composable
private fun EditionSelectorSection(
    item: SuiteAppItemState,
    isRu: Boolean,
    isSwitchingEdition: Boolean,
    onSelectEdition: (AppEdition) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val offlineSize = item.offlineAsset?.sizeBytes?.takeIf { it > 0L }?.let { formatSizeBytes(it, isRu) }
    val standardSize = item.standardAsset?.sizeBytes?.takeIf { it > 0L }?.let { formatSizeBytes(it, isRu) }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Text(
            text = stringResource(R.string.suite_detail_edition_title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )

        DetailCardSurface(padded = false) {
            Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                EditionOptionRow(
                    title = "Offline",
                    description = if (isRu) {
                        "Без доступа в интернет, без сетевых библиотек и фоновых запросов."
                    } else {
                        "No internet permission, no network libraries, and no background requests."
                    },
                    sizeLabel = offlineSize,
                    selected = item.selectedEdition == AppEdition.OFFLINE,
                    isInstalledEdition = item.installed.isInstalled && item.installed.detectedEdition == AppEdition.OFFLINE,
                    onClick = {
                        if (item.selectedEdition != AppEdition.OFFLINE) {
                            haptics.tick()
                            onSelectEdition(AppEdition.OFFLINE)
                        }
                    }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                EditionOptionRow(
                    title = "Standard",
                    description = if (isRu) {
                        "Включает опциональную E2EE-синхронизацию, удалённые протоколы и проверку обновлений (выключены по умолчанию)."
                    } else {
                        "Includes optional E2EE sync, remote protocols, and update checks (off by default)."
                    },
                    sizeLabel = standardSize,
                    selected = item.selectedEdition == AppEdition.STANDARD,
                    isInstalledEdition = item.installed.isInstalled && item.installed.detectedEdition == AppEdition.STANDARD,
                    onClick = {
                        if (item.selectedEdition != AppEdition.STANDARD) {
                            haptics.tick()
                            onSelectEdition(AppEdition.STANDARD)
                        }
                    }
                )
            }
        }

        OfflineUpdatesCallout()

        if (isSwitchingEdition) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.xxs),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapHoriz,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).size(InfoIconSize)
                )
                Text(
                    text = if (isRu) {
                        "Android переключит редакцию той же или более новой версией с тем же сертификатом подписи без потери локальных данных."
                    } else {
                        "Android switches editions cleanly on the same or newer version signed by the same certificate while keeping local data."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditionOptionRow(
    title: String,
    description: String,
    sizeLabel: String?,
    selected: Boolean,
    isInstalledEdition: Boolean,
    onClick: () -> Unit
) {
    val rowBg = if (selected) {
        PharosTheme.colors.accentSoft.copy(alpha = if (PharosTheme.colors.isDark) 0.45f else 0.5f)
    } else {
        Color.Transparent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(top = 2.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                if (sizeLabel != null) {
                    Text(
                        text = sizeLabel,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
                if (isInstalledEdition) {
                    Surface(shape = RoundedCornerShape(PharosCornerRadius.chip), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = stringResource(R.string.suite_status_installed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4)
        }
    }
}

@Composable
private fun OfflineUpdatesCallout() {
    val colors = PharosTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(ControlShape)
            .background(colors.accentSoft)
    ) {
        Box(modifier = Modifier.width(CalloutAccentBarWidth).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = colors.accentInk,
                modifier = Modifier.padding(top = 2.dp).size(InfoIconSize)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(stringResource(R.string.suite_offline_callout_title), style = MaterialTheme.typography.titleSmall, color = colors.accentInk, maxLines = 2)
                Text(stringResource(R.string.suite_offline_callout_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
private fun InstallPermissionNotice(isRu: Boolean, onRequestInstallPermission: () -> Unit) {
    val haptics = rememberPharosHaptics()
    val colors = PharosTheme.colors
    val border = rememberHairlineBorder()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = border
    ) {
        Column(modifier = Modifier.padding(PharosSpacing.md), verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Icon(
                    imageVector = Icons.Rounded.AdminPanelSettings,
                    contentDescription = null,
                    tint = colors.accentInk,
                    modifier = Modifier.padding(top = 2.dp).size(InfoIconSize)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.suite_error_permission_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                    Text(stringResource(R.string.suite_error_permission_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                }
            }
            OutlinedButton(
                onClick = {
                    haptics.tick()
                    onRequestInstallPermission()
                },
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(if (isRu) "Разрешить установку" else "Allow installs", style = MaterialTheme.typography.labelLarge, maxLines = 2)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionAndPipelineSection(
    item: SuiteAppItemState,
    targetEdition: AppEdition,
    selectedAssetSize: Long?,
    hasDownloadAsset: Boolean,
    isSwitchingEdition: Boolean,
    isRu: Boolean,
    onInstallOrUpdate: (AppEdition) -> Unit,
    onCancelInstall: () -> Unit,
    onLaunchApp: () -> Unit,
    onRequestInstallPermission: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val stage = item.installStage
    val editionName = editionLabel(targetEdition)
    val sizeSuffix = selectedAssetSize?.takeIf { it > 0L }?.let { " · ${formatSizeBytes(it, isRu)}" }.orEmpty()
    val openAppText = if (isRu) "Открыть приложение" else "Open app"

    when (stage) {
        is InstallStage.Downloading,
        InstallStage.VerifyingSha256,
        InstallStage.VerifyingSignature,
        InstallStage.Installing -> InstallPipelinePanel(stage = stage, isRu = isRu, onCancelInstall = onCancelInstall)

        InstallStage.Installed -> InstalledConfirmationPanel(isRu = isRu, onLaunchApp = onLaunchApp)

        is InstallStage.Error -> InstallErrorPanel(
            error = stage,
            canRetry = hasDownloadAsset,
            isRu = isRu,
            onRetry = {
                haptics.confirm()
                onInstallOrUpdate(targetEdition)
            },
            onRequestInstallPermission = onRequestInstallPermission
        )

        InstallStage.Idle -> Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            when {
                !item.installed.isInstalled -> {
                    val label = if (isRu) "Установить $editionName$sizeSuffix" else "Install $editionName$sizeSuffix"
                    FullWidthPrimaryButton(label, enabled = hasDownloadAsset) {
                        haptics.confirm()
                        onInstallOrUpdate(targetEdition)
                    }
                    if (!hasDownloadAsset) {
                        Text(
                            text = if (isRu) {
                                "Файл APK для выбранной редакции пока недоступен в текущем релизе."
                            } else {
                                "The APK for this edition is not available in the current release yet."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3
                        )
                    }
                }

                item.hasUpdate -> {
                    val latest = formatVersionLabel(item.latestRelease?.versionName)
                    val label = if (isRu) "Обновить до $latest$sizeSuffix" else "Update to $latest$sizeSuffix"
                    FullWidthPrimaryButton(label, enabled = hasDownloadAsset) {
                        haptics.confirm()
                        onInstallOrUpdate(targetEdition)
                    }
                    FullWidthOutlinedButton(openAppText) {
                        haptics.tick()
                        onLaunchApp()
                    }
                }

                isSwitchingEdition -> {
                    val label = if (isRu) "Установить $editionName$sizeSuffix" else "Switch to $editionName$sizeSuffix"
                    FullWidthPrimaryButton(label, enabled = hasDownloadAsset) {
                        haptics.confirm()
                        onInstallOrUpdate(targetEdition)
                    }
                    FullWidthOutlinedButton(openAppText) {
                        haptics.tick()
                        onLaunchApp()
                    }
                }

                else -> {
                    FullWidthPrimaryButton(openAppText) {
                        haptics.tick()
                        onLaunchApp()
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = PharosTheme.colors.success, modifier = Modifier.size(StepIndicatorSize))
                            Text(
                                text = stringResource(R.string.suite_status_up_to_date),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                        if (hasDownloadAsset) {
                            TextButton(
                                onClick = {
                                    haptics.confirm()
                                    onInstallOrUpdate(targetEdition)
                                },
                                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            ) {
                                Text(stringResource(R.string.suite_action_reinstall), style = MaterialTheme.typography.labelLarge, color = PharosTheme.colors.accentInk, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstallPipelinePanel(stage: InstallStage, isRu: Boolean, onCancelInstall: () -> Unit) {
    val haptics = rememberPharosHaptics()
    val colors = PharosTheme.colors
    val activeIndex = when (stage) {
        is InstallStage.Downloading -> 0
        InstallStage.VerifyingSha256 -> 1
        InstallStage.VerifyingSignature -> 2
        InstallStage.Installing -> 3
        else -> 0
    }
    val downloadLabel = when {
        stage is InstallStage.Downloading && stage.totalBytes > 0L -> {
            val read = formatSizeBytes(stage.bytesRead, isRu)
            val total = formatSizeBytes(stage.totalBytes, isRu)
            if (isRu) "Скачивание $read / $total" else "Downloading $read / $total"
        }
        stage is InstallStage.Downloading && stage.bytesRead > 0L -> {
            val read = formatSizeBytes(stage.bytesRead, isRu)
            if (isRu) "Скачивание $read" else "Downloading $read"
        }
        else -> if (isRu) "Скачивание APK" else "Download APK"
    }
    val steps = listOf(
        downloadLabel,
        if (isRu) "Проверка SHA-256" else "Verify SHA-256",
        if (isRu) "Проверка подписи APK" else "Verify APK signature",
        if (isRu) "Установка системой" else "System install"
    )

    DetailCardSurface {
        steps.forEachIndexed { index, label ->
            val isDone = index < activeIndex
            val isActive = index == activeIndex
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                    when {
                        isDone -> Icon(Icons.Rounded.CheckCircle, null, tint = colors.success, modifier = Modifier.size(StepIndicatorSize))
                        isActive -> CircularProgressIndicator(Modifier.size(StepIndicatorSize), strokeWidth = StepStrokeWidth, color = MaterialTheme.colorScheme.primary)
                        else -> Box(Modifier.size(StepIndicatorSize).padding(5.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum"
                        ),
                        color = when {
                            isActive -> MaterialTheme.colorScheme.onSurface
                            isDone -> colors.success
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (isActive && stage is InstallStage.Downloading) {
                    val progressModifier = Modifier
                        .fillMaxWidth()
                        .padding(start = StepIndicatorSize + PharosSpacing.sm)
                        .height(ProgressTrackHeight)
                        .clip(CircleShape)
                    if (stage.totalBytes > 0L) {
                        val fraction = (stage.bytesRead.toFloat() / stage.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = progressModifier,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = progressModifier,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }
        FullWidthOutlinedButton(stringResource(R.string.suite_action_cancel)) {
            haptics.tick()
            onCancelInstall()
        }
    }
}

@Composable
private fun InstalledConfirmationPanel(isRu: Boolean, onLaunchApp: () -> Unit) {
    val haptics = rememberPharosHaptics()
    DetailCardSurface {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            Icon(Icons.Rounded.CheckCircle, null, tint = PharosTheme.colors.success, modifier = Modifier.size(InfoIconSize))
            Text(
                text = if (isRu) "Приложение установлено и проверено" else "App verified and installed",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2
            )
        }
        FullWidthPrimaryButton(stringResource(R.string.suite_action_open)) {
            haptics.tick()
            onLaunchApp()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstallErrorPanel(
    error: InstallStage.Error,
    canRetry: Boolean,
    isRu: Boolean,
    onRetry: () -> Unit,
    onRequestInstallPermission: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val isCancelled = error.messageKey == InstallErrorKind.CANCELLED
    val isPermissionError = error.messageKey == InstallErrorKind.PERMISSION_REQUIRED
    val iconTint = if (isCancelled) MaterialTheme.colorScheme.onSurfaceVariant else PharosTheme.colors.danger

    DetailCardSurface {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = iconTint, modifier = Modifier.padding(top = 2.dp).size(InfoIconSize))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(installErrorTitle(error.messageKey, isRu), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                Text(installErrorBody(error.messageKey, error.detail, isRu), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            if (isPermissionError) {
                Button(
                    onClick = {
                        haptics.tick()
                        onRequestInstallPermission()
                    },
                    shape = ControlShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(if (isRu) "Разрешить установку" else "Allow installs", style = MaterialTheme.typography.labelLarge, maxLines = 2)
                }
            }
            if (canRetry) {
                val retryLabel = stringResource(R.string.suite_action_retry)
                if (isPermissionError) {
                    OutlinedButton(onClick = onRetry, shape = ControlShape, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                        Text(retryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                } else {
                    Button(onClick = onRetry, shape = ControlShape, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                        Text(retryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChangelogSection(
    release: GitHubReleaseInfo?,
    fallbackReleasesUrl: String,
    isRu: Boolean,
    onOpenGitHub: (String) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val releaseDate = remember(release?.publishedAtIso) { extractIsoDate(release?.publishedAtIso.orEmpty()) }
    val blocks = remember(release?.sanitizedChangelog) { parseDetailChangelogBlocks(release?.sanitizedChangelog.orEmpty()) }
    val releaseUrl = release?.htmlUrl?.takeIf { it.isNotBlank() } ?: fallbackReleasesUrl

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Text(
            text = stringResource(R.string.suite_detail_release_notes),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        if (release != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                if (release.tagName.isNotBlank()) {
                    Text(release.tagName, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = PharosTheme.colors.accentInk, maxLines = 2)
                }
                if (release.tagName.isNotBlank() && releaseDate.isNotEmpty()) {
                    Text("·", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (releaseDate.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.suite_updates_published_at, releaseDate),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2
                    )
                }
            }
        }

        if (blocks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                blocks.forEach { block ->
                    when (block) {
                        is DetailChangelogBlock.Heading -> Text(
                            text = formatInlineMarkdown(block.text),
                            style = if (block.level <= 2) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = PharosSpacing.xs)
                        )
                        is DetailChangelogBlock.Bullet -> BulletLine(text = block.text, formatMarkdown = true)
                        is DetailChangelogBlock.Paragraph -> Text(
                            text = formatInlineMarkdown(block.text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            Text(stringResource(R.string.suite_detail_no_release_notes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OutlinedButton(
            onClick = {
                haptics.tick()
                onOpenGitHub(releaseUrl)
            },
            shape = ControlShape,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(ActionIconSize))
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(if (isRu) "Открыть релиз на GitHub" else "Open release on GitHub", style = MaterialTheme.typography.labelLarge, maxLines = 2)
        }
        Text(
            text = if (isRu) {
                "Самостоятельная установка APK напрямую из GitHub Releases всегда остаётся доступной."
            } else {
                "Standalone APK installation directly from GitHub Releases always remains available."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DetailCardSurface(padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = rememberHairlineBorder()
    ) {
        Column(
            modifier = if (padded) Modifier.fillMaxWidth().padding(PharosSpacing.md) else Modifier.fillMaxWidth(),
            verticalArrangement = if (padded) Arrangement.spacedBy(PharosSpacing.sm) else Arrangement.Top,
            content = content
        )
    }
}

@Composable
private fun FullWidthPrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 2)
    }
}

@Composable
private fun FullWidthOutlinedButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = ControlShape,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 2)
    }
}

@Composable
private fun rememberHairlineBorder(): BorderStroke? {
    val colors = PharosTheme.colors
    return remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineWidth, colors.hairline) else null
    }
}

@Composable
private fun BulletLine(text: String, formatMarkdown: Boolean = false) {
    val content = if (formatMarkdown) formatInlineMarkdown(text) else AnnotatedString(text)
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Box(
            modifier = Modifier
                .padding(top = 8.dp)
                .size(BulletDotSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant)
        )
        Text(content, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun installErrorTitle(kind: InstallErrorKind, isRu: Boolean): String = when (kind) {
    InstallErrorKind.PERMISSION_REQUIRED -> stringResource(R.string.suite_error_permission_title)
    InstallErrorKind.MISSING_ASSET -> if (isRu) "Файл APK не найден" else "APK file not found"
    InstallErrorKind.MISSING_CHECKSUMS -> if (isRu) "Нет контрольных сумм" else "Checksums missing"
    InstallErrorKind.HASH_MISMATCH -> stringResource(R.string.suite_error_sha256_title)
    InstallErrorKind.SIGNATURE_MISMATCH -> stringResource(R.string.suite_error_signature_title)
    InstallErrorKind.DOWNGRADE_REJECTED -> if (isRu) "Версия ниже установленной" else "Older version rejected"
    InstallErrorKind.OFFLINE_HAS_INTERNET -> if (isRu) "Неожиданное разрешение сети" else "Unexpected network permission"
    InstallErrorKind.NETWORK_ERROR -> stringResource(R.string.suite_error_network_title)
    InstallErrorKind.BLOCKED_URL -> stringResource(R.string.suite_error_host_blocked_title)
    InstallErrorKind.INSTALL_FAILED -> if (isRu) "Установка не завершена" else "Installation failed"
    InstallErrorKind.CANCELLED -> stringResource(R.string.suite_stage_cancelled)
}

@Composable
private fun installErrorBody(kind: InstallErrorKind, detail: String, isRu: Boolean): String {
    val cleanDetail = detail.trim()
    return when (kind) {
        InstallErrorKind.PERMISSION_REQUIRED -> stringResource(R.string.suite_error_permission_body)
        InstallErrorKind.MISSING_ASSET -> if (isRu) {
            "В текущем релизе нет APK-файла для выбранной редакции. Попробуйте обновить каталог позже или открыть GitHub Releases."
        } else {
            "This release does not contain an APK for the selected edition. Refresh the catalog later or open GitHub Releases."
        }
        InstallErrorKind.MISSING_CHECKSUMS -> if (isRu) {
            "В релизе отсутствует файл контрольных сумм (SHA256SUMS.txt или .sha256), поэтому установка остановлена до проверки подлинности."
        } else {
            "The release checksum file (SHA256SUMS.txt or .sha256) is missing, so installation was stopped before verification."
        }
        InstallErrorKind.HASH_MISMATCH -> stringResource(R.string.suite_error_sha256_body)
        InstallErrorKind.SIGNATURE_MISMATCH -> stringResource(R.string.suite_error_signature_body)
        InstallErrorKind.DOWNGRADE_REJECTED -> if (isRu) {
            "Android запрещает установку сборки с меньшим номером версии поверх установленного приложения."
        } else {
            "Android does not allow installing a lower version code over the currently installed app."
        }
        InstallErrorKind.OFFLINE_HAS_INTERNET -> if (isRu) {
            "Офлайн-APK неожиданно запросил разрешение INTERNET и был заблокирован до установки."
        } else {
            "The offline APK unexpectedly declared INTERNET permission and was blocked before install."
        }
        InstallErrorKind.NETWORK_ERROR -> stringResource(R.string.suite_error_network_body)
        InstallErrorKind.BLOCKED_URL -> stringResource(R.string.suite_error_host_blocked_body)
        InstallErrorKind.INSTALL_FAILED -> if (cleanDetail.isNotEmpty()) {
            stringResource(R.string.suite_error_installer_failed, cleanDetail)
        } else {
            stringResource(R.string.suite_error_unknown)
        }
        InstallErrorKind.CANCELLED -> stringResource(R.string.suite_error_user_cancelled)
    }
}

private fun editionLabel(edition: AppEdition): String = when (edition) {
    AppEdition.OFFLINE -> "Offline"
    AppEdition.STANDARD -> "Standard"
}

private fun formatVersionLabel(versionName: String?): String {
    val clean = versionName?.trim().orEmpty()
    if (clean.isEmpty()) return "—"
    return if (clean.startsWith("v", ignoreCase = true)) clean else "v$clean"
}

private fun formatSizeBytes(bytes: Long, isRu: Boolean): String {
    if (bytes <= 0L) return if (isRu) "0 КБ" else "0 KB"
    val mbUnit = if (isRu) "МБ" else "MB"
    val kbUnit = if (isRu) "КБ" else "KB"
    return if (bytes >= BYTES_PER_MB) {
        String.format(Locale.US, "%.2f %s", bytes / BYTES_PER_MB, mbUnit)
    } else {
        String.format(Locale.US, "%.0f %s", (bytes / BYTES_PER_KB).coerceAtLeast(1.0), kbUnit)
    }
}

private fun extractIsoDate(publishedAt: String): String {
    val trimmed = publishedAt.trim()
    val tIndex = trimmed.indexOf('T')
    if (tIndex > 0) return trimmed.substring(0, tIndex)
    val spaceIndex = trimmed.indexOf(' ')
    if (spaceIndex > 0) return trimmed.substring(0, spaceIndex)
    return trimmed
}

@Immutable
private sealed interface DetailChangelogBlock {
    data class Heading(val level: Int, val text: String) : DetailChangelogBlock
    data class Bullet(val text: String) : DetailChangelogBlock
    data class Paragraph(val text: String) : DetailChangelogBlock
}

private fun parseDetailChangelogBlocks(raw: String): List<DetailChangelogBlock> {
    if (raw.isBlank()) return emptyList()
    val result = mutableListOf<DetailChangelogBlock>()
    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        when {
            trimmed.startsWith("### ") -> trimmed.removePrefix("### ").trim().takeIf { it.isNotEmpty() }?.let { result.add(DetailChangelogBlock.Heading(3, it)) }
            trimmed.startsWith("## ") -> trimmed.removePrefix("## ").trim().takeIf { it.isNotEmpty() }?.let { result.add(DetailChangelogBlock.Heading(2, it)) }
            trimmed.startsWith("# ") -> trimmed.removePrefix("# ").trim().takeIf { it.isNotEmpty() }?.let { result.add(DetailChangelogBlock.Heading(1, it)) }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> trimmed.substring(2).trim().takeIf { it.isNotEmpty() }?.let { result.add(DetailChangelogBlock.Bullet(it)) }
            else -> result.add(DetailChangelogBlock.Paragraph(trimmed))
        }
    }
    return result
}

private fun formatInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < text.length) {
        when {
            text.startsWith("**", index) -> {
                val end = text.indexOf("**", index + 2)
                if (end > index + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(text.substring(index + 2, end))
                    pop()
                    index = end + 2
                } else {
                    append("**")
                    index += 2
                }
            }
            text[index] == '`' -> {
                val end = text.indexOf('`', index + 1)
                if (end > index + 1) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace))
                    append(text.substring(index + 1, end))
                    pop()
                    index = end + 1
                } else {
                    append('`')
                    index += 1
                }
            }
            else -> {
                append(text[index])
                index += 1
            }
        }
    }
}

@Composable
private fun rememberAppIconBitmap(iconResId: Int): ImageBitmap? {
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { AppIconSize.roundToPx().coerceAtLeast(1) }
    return remember(context, iconResId, sizePx) {
        runCatching {
            val drawable = ContextCompat.getDrawable(context, iconResId) ?: return@runCatching null
            drawable.toBitmap(width = sizePx, height = sizePx).asImageBitmap()
        }.getOrNull()
    }
}
