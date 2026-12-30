package team.pharos.suite.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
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
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.GITHUB_ORG
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.sync.update.GitHubReleaseInfo

private val AppIconSize = 56.dp
private val AppIconCorner = 14.dp
private val AccentUnderlineWidth = 44.dp
private val AccentUnderlineHeight = 3.dp
private val BulletDotSize = 5.dp
private val ContentMaxWidth = 720.dp

internal val DetailHairlineWidth = 0.5.dp
internal val DetailActionIconSize = 18.dp
internal val DetailInfoIconSize = 20.dp
internal val DetailSurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
internal val DetailControlShape = RoundedCornerShape(PharosCornerRadius.control)

private const val BYTES_PER_KB = 1024.0
private const val BYTES_PER_MB = 1024.0 * 1024.0
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_ORG_PATH_PREFIX = "/$GITHUB_ORG/"
private const val SAFE_ORG_FALLBACK_URL = "https://$ALLOWED_RELEASE_HOST/$GITHUB_ORG"
private val PACKAGE_ID_PATTERN = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")
private val DETAIL_REPO_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")

internal const val DETAIL_ACTION_DEBOUNCE_MS = 500L
internal const val DETAIL_CHANGELOG_PREVIEW_LIMIT = 10
internal const val DETAIL_CHANGELOG_MAX_CHARS = 8000

internal enum class DetailPrimaryActionKind { INSTALL, UPDATE, SWITCH_EDITION, OPEN }

@Immutable
internal sealed interface DetailChangelogBlock {
    data class Heading(val level: Int, val text: String) : DetailChangelogBlock
    data class Bullet(val text: String) : DetailChangelogBlock
    data class Paragraph(val text: String) : DetailChangelogBlock
}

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
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    }
    val actionGate = rememberDetailActionGate()

    val targetEdition = item.entry.normalizeEdition(item.selectedEdition)
    val selectedAsset = item.assetForEdition(targetEdition)
    val checksumsAsset = item.checksumsAssetForEdition(targetEdition)
    val hasDownloadAsset = item.latestRelease != null && selectedAsset != null
    val isSwitchingEdition = detailIsSwitchingEdition(item, targetEdition)
    val canManageInstalledApp = detailCanOfferUninstallAction(item)

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Scaffold(
            topBar = {
                PharosTopBar(
                    title = item.entry.displayName,
                    onBack = { actionGate.run(onDismiss) },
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
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)),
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
                    AppDetailEditionSection(item = item, isRu = isRu, locale = locale, isSwitchingEdition = isSwitchingEdition, onSelectEdition = onSelectEdition)
                    if (!canInstallPackages) {
                        DetailInstallPermissionNotice(isRu = isRu, onRequestInstallPermission = { actionGate.run(onRequestInstallPermission) })
                    }
                    if (item.installStage == InstallStage.Idle) {
                        DetailIdleActionsSection(
                            item = item, targetEdition = targetEdition, selectedAssetSize = selectedAsset?.sizeBytes,
                            hasDownloadAsset = hasDownloadAsset, isSwitchingEdition = isSwitchingEdition,
                            canManageInstalledApp = canManageInstalledApp, isRu = isRu, locale = locale,
                            onInstallOrUpdate = { edition -> actionGate.run { onInstallOrUpdate(edition) } },
                            onLaunchApp = { actionGate.run(onLaunchApp) },
                            onOpenAppSettings = { actionGate.run { openSystemAppSettings(context, item.entry.packageId) } }
                        )
                    } else {
                        AppDetailPipelineStageSection(
                            stage = item.installStage, canRetry = hasDownloadAsset, isRu = isRu, locale = locale,
                            onRetry = { actionGate.run { onInstallOrUpdate(targetEdition) } },
                            onCancelInstall = { actionGate.run(onCancelInstall) },
                            onLaunchApp = { actionGate.run(onLaunchApp) },
                            onRequestInstallPermission = { actionGate.run(onRequestInstallPermission) }
                        )
                    }
                    DetailTechnicalVerificationExpander(
                        item = item, targetEdition = targetEdition, selectedAssetName = selectedAsset?.name,
                        selectedAssetSize = selectedAsset?.sizeBytes, checksumsAssetName = checksumsAsset?.name, isRu = isRu, locale = locale
                    )
                    HorizontalDivider(thickness = DetailHairlineWidth, color = PharosTheme.colors.hairline)
                    DetailChangelogSection(
                        release = item.latestRelease, fallbackReleasesUrl = item.entry.releasesUrl(),
                        isRu = isRu, locale = locale, onOpenGitHub = { url -> actionGate.run { onOpenGitHub(url) } }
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
    val headerSubtitle = remember(item.entry.id, item.entry.isOfflineOnly, item.entry.supportsOfflineEdition, isRu) {
        detailHeaderSubtitle(item, isRu)
    }
    val installedText = if (item.installed.isInstalled) {
        val version = detailFormatVersionLabel(item.installed.versionName)
        val editionPart = item.installed.detectedEdition
            ?.takeIf { item.entry.supportsOfflineEdition }
            ?.let { " (${detailEditionLabel(it)})" }
            .orEmpty()
        "${stringResource(R.string.suite_detail_installed_version)}: $version$editionPart"
    } else {
        stringResource(R.string.suite_status_not_installed)
    }
    val availableText = item.latestRelease?.versionName?.takeIf { it.isNotBlank() }
        ?.let { "${stringResource(R.string.suite_detail_latest_version)}: ${detailFormatVersionLabel(it)}" }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
            Box(
                modifier = Modifier.size(AppIconSize).clip(RoundedCornerShape(AppIconCorner))
                    .border(DetailHairlineWidth, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(AppIconCorner))
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center
            ) {
                if (iconBitmap != null) {
                    Image(bitmap = iconBitmap, contentDescription = item.entry.displayName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.entry.displayName, style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(text = headerSubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(modifier = Modifier.width(AccentUnderlineWidth).height(AccentUnderlineHeight).clip(CircleShape).background(accentColor))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
            Text(text = installedText, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (availableText != null) {
                Text("·", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = availableText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                    color = if (item.hasUpdate) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (item.installed.isInstalled && !item.installed.isOfficialSignature) {
            Text(
                text = if (isRu) "Установленная копия подписана другим ключом. Перед переходом сохраните данные." else "The installed copy uses a different signing key. Back up your data before replacing it.",
                style = MaterialTheme.typography.bodySmall, color = PharosTheme.colors.warning, maxLines = 4
            )
        }
        Text(text = summary, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            highlights.take(3).forEach { DetailBulletLine(text = it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailIdleActionsSection(
    item: SuiteAppItemState,
    targetEdition: AppEdition,
    selectedAssetSize: Long?,
    hasDownloadAsset: Boolean,
    isSwitchingEdition: Boolean,
    canManageInstalledApp: Boolean,
    isRu: Boolean,
    locale: Locale,
    onInstallOrUpdate: (AppEdition) -> Unit,
    onLaunchApp: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val editionName = detailEditionLabel(targetEdition)
    val sizeSuffix = selectedAssetSize?.takeIf { it > 0L }?.let { " · ${detailFormatSizeBytes(it, isRu, locale)}" }.orEmpty()
    val openAppText = if (isRu) "Открыть приложение" else "Open app"

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        when (detailResolvePrimaryAction(item, targetEdition)) {
            DetailPrimaryActionKind.INSTALL -> {
                val label = if (isRu) "Установить $editionName$sizeSuffix" else "Install $editionName$sizeSuffix"
                DetailFullWidthPrimaryButton(label, enabled = hasDownloadAsset) { haptics.confirm(); onInstallOrUpdate(targetEdition) }
                if (!hasDownloadAsset) {
                    Text(
                        text = if (isRu) "Файл установки для выбранной редакции пока недоступен в текущем релизе." else "The installer file for this edition is not available in the current release yet.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4
                    )
                }
            }
            DetailPrimaryActionKind.UPDATE -> {
                val latest = detailFormatVersionLabel(item.latestRelease?.versionName)
                val label = if (isRu) "Обновить до $latest$sizeSuffix" else "Update to $latest$sizeSuffix"
                DetailFullWidthPrimaryButton(label, enabled = hasDownloadAsset) { haptics.confirm(); onInstallOrUpdate(targetEdition) }
                DetailFullWidthOutlinedButton(openAppText) { haptics.tick(); onLaunchApp() }
            }
            DetailPrimaryActionKind.SWITCH_EDITION -> {
                val label = if (isRu) "Установить $editionName$sizeSuffix" else "Switch to $editionName$sizeSuffix"
                DetailFullWidthPrimaryButton(label, enabled = hasDownloadAsset) { haptics.confirm(); onInstallOrUpdate(targetEdition) }
                DetailFullWidthOutlinedButton(openAppText) { haptics.tick(); onLaunchApp() }
            }
            DetailPrimaryActionKind.OPEN -> {
                DetailFullWidthPrimaryButton(openAppText) { haptics.tick(); onLaunchApp() }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = PharosTheme.colors.success, modifier = Modifier.size(DetailActionIconSize))
                        Text(stringResource(R.string.suite_status_up_to_date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (hasDownloadAsset && !isSwitchingEdition) {
                        TextButton(onClick = { haptics.confirm(); onInstallOrUpdate(targetEdition) }, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                            Text(stringResource(R.string.suite_action_reinstall), style = MaterialTheme.typography.labelLarge, color = PharosTheme.colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (canManageInstalledApp) {
            DetailCardSurface(padded = false) {
                PharosListRow(
                    title = stringResource(R.string.suite_detail_app_info),
                    subtitle = if (isRu) "Открыть страницу приложения в Android: разрешения, память и удаление." else "Open Android app settings to manage permissions, storage, or uninstall.",
                    subtitleMaxLines = 6,
                    leading = { Icon(Icons.Rounded.Settings, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(DetailInfoIconSize)) },
                    trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(DetailActionIconSize)) },
                    onClick = { haptics.tick(); onOpenAppSettings() }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailChangelogSection(
    release: GitHubReleaseInfo?,
    fallbackReleasesUrl: String,
    isRu: Boolean,
    locale: Locale,
    onOpenGitHub: (String) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val releaseDate = remember(release?.publishedAtIso, locale) { detailFormatPublishedDate(release?.publishedAtIso.orEmpty(), locale) }
    val blocks = remember(release?.sanitizedChangelog) { detailParseChangelogBlocks(detailSanitizeChangelogText(release?.sanitizedChangelog.orEmpty())) }
    val releaseUrl = remember(release?.htmlUrl, fallbackReleasesUrl) { detailValidateReleaseUrl(release?.htmlUrl, fallbackReleasesUrl) }
    var showFullNotes by rememberSaveable(release?.tagName) { mutableStateOf(false) }
    val hasOverflow = blocks.size > DETAIL_CHANGELOG_PREVIEW_LIMIT
    val visibleBlocks = remember(blocks, showFullNotes) {
        if (showFullNotes || blocks.size <= DETAIL_CHANGELOG_PREVIEW_LIMIT) blocks else blocks.take(DETAIL_CHANGELOG_PREVIEW_LIMIT)
    }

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
                    Text(release.tagName, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = PharosTheme.colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (release.tagName.isNotBlank() && releaseDate.isNotEmpty()) {
                    Text("·", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (releaseDate.isNotEmpty()) {
                    Text(stringResource(R.string.suite_updates_published_at, releaseDate), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (visibleBlocks.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                visibleBlocks.forEach { block ->
                    when (block) {
                        is DetailChangelogBlock.Heading -> Text(
                            text = formatInlineMarkdown(block.text),
                            style = if (block.level <= 2) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = PharosSpacing.xs)
                        )
                        is DetailChangelogBlock.Bullet -> DetailBulletLine(text = block.text, formatMarkdown = true)
                        is DetailChangelogBlock.Paragraph -> Text(formatInlineMarkdown(block.text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (hasOverflow) {
                TextButton(
                    onClick = { haptics.tick(); showFullNotes = !showFullNotes },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    val toggleText = if (showFullNotes) {
                        if (isRu) "Свернуть описание" else "Show less"
                    } else {
                        if (isRu) "Показать все изменения" else "Show all changes"
                    }
                    Text(toggleText, style = MaterialTheme.typography.labelLarge, color = PharosTheme.colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Text(stringResource(R.string.suite_detail_no_release_notes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OutlinedButton(
            onClick = { haptics.tick(); onOpenGitHub(releaseUrl) },
            shape = DetailControlShape,
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(DetailActionIconSize))
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(if (isRu) "Открыть релиз на GitHub" else "Open release on GitHub", style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            text = if (isRu) "Установить файл напрямую со страницы релизов на GitHub можно в любой момент." else "You can always download and install directly from the GitHub releases page.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun DetailCardSurface(padded: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DetailSurfaceShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = rememberDetailHairlineBorder()
    ) {
        Column(
            modifier = if (padded) Modifier.fillMaxWidth().padding(PharosSpacing.md) else Modifier.fillMaxWidth(),
            verticalArrangement = if (padded) Arrangement.spacedBy(PharosSpacing.sm) else Arrangement.Top,
            content = content
        )
    }
}

@Composable
internal fun DetailFullWidthPrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = DetailControlShape,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DetailFullWidthOutlinedButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = DetailControlShape,
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun rememberDetailHairlineBorder(): BorderStroke? {
    val colors = PharosTheme.colors
    return remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(DetailHairlineWidth, colors.hairline) else null
    }
}

@Composable
internal fun DetailBulletLine(text: String, formatMarkdown: Boolean = false) {
    val content = if (formatMarkdown) formatInlineMarkdown(text) else AnnotatedString(text)
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Box(modifier = Modifier.padding(top = 8.dp).size(BulletDotSize).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant))
        Text(content, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
    }
}

private class DetailActionGate(private val debounceMs: Long) {
    private var lastActionAtMs: Long? = null
    fun run(block: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (detailShouldRunAction(lastActionAtMs, now, debounceMs)) {
            lastActionAtMs = now
            block()
        }
    }
}

@Composable
private fun rememberDetailActionGate(debounceMs: Long = DETAIL_ACTION_DEBOUNCE_MS): DetailActionGate =
    remember(debounceMs) { DetailActionGate(debounceMs) }

private fun openSystemAppSettings(context: Context, packageId: String): Boolean {
    if (!detailIsValidPackageId(packageId)) return false
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageId, null))
        .apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

internal fun detailShouldRunAction(
    lastActionAtMs: Long?,
    nowMs: Long,
    debounceMs: Long = DETAIL_ACTION_DEBOUNCE_MS
): Boolean = lastActionAtMs == null || nowMs < lastActionAtMs || (nowMs - lastActionAtMs) >= debounceMs

internal fun detailIsSwitchingEdition(
    item: SuiteAppItemState,
    targetEdition: AppEdition = item.entry.normalizeEdition(item.selectedEdition)
): Boolean = item.entry.supportsOfflineEdition &&
    item.entry.supportsStandardEdition &&
    item.installed.isInstalled &&
    item.installed.detectedEdition != null &&
    item.installed.detectedEdition != targetEdition

internal fun detailResolvePrimaryAction(
    item: SuiteAppItemState,
    targetEdition: AppEdition = item.entry.normalizeEdition(item.selectedEdition)
): DetailPrimaryActionKind = when {
    !item.installed.isInstalled -> DetailPrimaryActionKind.INSTALL
    item.hasUpdate -> DetailPrimaryActionKind.UPDATE
    detailIsSwitchingEdition(item, targetEdition) -> DetailPrimaryActionKind.SWITCH_EDITION
    else -> DetailPrimaryActionKind.OPEN
}

internal fun detailCanOfferUninstallAction(item: SuiteAppItemState): Boolean =
    item.installed.isInstalled && item.entry.id != SuiteCatalog.HUB.id && detailIsValidPackageId(item.entry.packageId)

internal fun detailIsValidPackageId(packageId: String): Boolean = PACKAGE_ID_PATTERN.matches(packageId.trim())

internal fun detailHeaderSubtitle(item: SuiteAppItemState, isRu: Boolean): String = when {
    item.entry.isOfflineOnly -> if (isRu) "Только офлайн · 0 разрешений" else "Offline only · 0 permissions"
    item.entry.supportsOfflineEdition -> if (isRu) "Доступны Offline и Standard" else "Offline & Standard editions"
    else -> if (isRu) "Каталог и установщик Pharos" else "Pharos app catalog & updater"
}

internal fun detailFormatVersionLabel(versionName: String?): String {
    val clean = versionName?.trim().orEmpty()
    if (clean.isEmpty()) return "—"
    return if (clean.startsWith("v", ignoreCase = true)) clean else "v$clean"
}

internal fun detailFormatSizeBytes(bytes: Long, isRu: Boolean, locale: Locale = Locale.getDefault()): String {
    if (bytes <= 0L) return if (isRu) "0 КБ" else "0 KB"
    val mbUnit = if (isRu) "МБ" else "MB"
    val kbUnit = if (isRu) "КБ" else "KB"
    return if (bytes >= BYTES_PER_MB) {
        String.format(locale, "%.2f %s", bytes / BYTES_PER_MB, mbUnit)
    } else {
        String.format(locale, "%.0f %s", (bytes / BYTES_PER_KB).coerceAtLeast(1.0), kbUnit)
    }
}

internal fun detailExtractIsoDate(publishedAt: String): String {
    val trimmed = publishedAt.trim()
    val tIndex = trimmed.indexOf('T')
    if (tIndex > 0) return trimmed.substring(0, tIndex)
    val spaceIndex = trimmed.indexOf(' ')
    if (spaceIndex > 0) return trimmed.substring(0, spaceIndex)
    return trimmed
}

internal fun detailFormatPublishedDate(publishedAtIso: String, locale: Locale = Locale.getDefault()): String {
    val isoDate = detailExtractIsoDate(publishedAtIso)
    if (isoDate.isEmpty()) return ""
    return runCatching {
        LocalDate.parse(isoDate).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    }.getOrElse { isoDate }
}

internal fun detailSanitizeChangelogText(raw: String, maxChars: Int = DETAIL_CHANGELOG_MAX_CHARS): String {
    if (raw.isBlank()) return ""
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    val sb = StringBuilder(minOf(normalized.length, maxChars))
    for (ch in normalized) {
        if (sb.length >= maxChars) break
        if (isDisallowedTextControl(ch)) continue
        sb.append(if (ch == '\t') ' ' else ch)
    }
    return sb.toString().trim()
}

private fun isDisallowedTextControl(ch: Char): Boolean {
    if (ch == '\n' || ch == '\t') return false
    if (ch.isISOControl()) return true
    return ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' || ch == '\u200E' || ch == '\u200F' || ch == '\uFEFF'
}

internal fun detailParseChangelogBlocks(raw: String): List<DetailChangelogBlock> {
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

internal fun detailIsAllowedReleaseUrl(rawUrl: String?): Boolean {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || isDisallowedTextControl(it) || it == '\\' }) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val host = uri.host?.lowercase(Locale.ROOT) ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true) || host != ALLOWED_RELEASE_HOST || host.endsWith('.')) return false
    val rawAuthority = uri.rawAuthority ?: return false
    if (uri.rawUserInfo != null || '@' in rawAuthority || rawAuthority.endsWith(':')) return false
    if (uri.port != -1 && uri.port != 443) return false
    if (uri.rawQuery != null || uri.rawFragment != null) return false
    val rawPath = uri.rawPath ?: return false
    val lowerPath = rawPath.lowercase(Locale.ROOT)
    if (!lowerPath.startsWith(ALLOWED_ORG_PATH_PREFIX.lowercase(Locale.ROOT))) return false
    if (lowerPath.contains("..") || lowerPath.contains("//") ||
        lowerPath.contains("%2e") || lowerPath.contains("%2f") ||
        lowerPath.contains("%5c") || lowerPath.contains("%00") ||
        lowerPath.contains("%0a") || lowerPath.contains("%0d")
    ) {
        return false
    }
    val segments = rawPath.split('/').filter { it.isNotEmpty() }
    return segments.size >= 2 && DETAIL_REPO_SEGMENT_REGEX.matches(segments[1]) && segments.none { it == "." || it == ".." }
}

internal fun detailValidateReleaseUrl(rawUrl: String?, fallbackUrl: String): String = when {
    detailIsAllowedReleaseUrl(rawUrl) -> rawUrl!!.trim()
    detailIsAllowedReleaseUrl(fallbackUrl) -> fallbackUrl.trim()
    else -> SAFE_ORG_FALLBACK_URL
}

private fun formatInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var index = 0
    while (index < text.length) {
        when {
            text.startsWith("**", index) -> {
                val end = text.indexOf("**", index + 2)
                if (end > index + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(text.substring(index + 2, end)); pop(); index = end + 2
                } else {
                    append("**"); index += 2
                }
            }
            text[index] == '`' -> {
                val end = text.indexOf('`', index + 1)
                if (end > index + 1) {
                    pushStyle(SpanStyle(fontFamily = FontFamily.Monospace)); append(text.substring(index + 1, end)); pop(); index = end + 1
                } else {
                    append('`'); index += 1
                }
            }
            else -> {
                append(text[index]); index += 1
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
