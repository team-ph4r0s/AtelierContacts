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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.GITHUB_ORG

private val CalloutAccentBarWidth = 3.dp
private val StepIndicatorSize = 18.dp
private val StepStrokeWidth = 2.dp
private val ProgressTrackHeight = 6.dp
private val ExpandChevronSize = 22.dp
private const val EXPAND_ANIMATION_MS = 200
private const val COPIED_RESET_DELAY_MS = 1800L
private const val MAX_ERROR_DETAIL_CHARS = 180

@Composable
internal fun AppDetailEditionSection(
    item: SuiteAppItemState,
    isRu: Boolean,
    locale: Locale,
    isSwitchingEdition: Boolean,
    onSelectEdition: (AppEdition) -> Unit
) {
    if (item.entry.isOfflineOnly) {
        OfflineOnlyEditionSection(item = item, isRu = isRu, locale = locale)
    } else if (item.entry.supportsOfflineEdition) {
        EditionSelectorSection(item = item, isRu = isRu, locale = locale, isSwitchingEdition = isSwitchingEdition, onSelectEdition = onSelectEdition)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineOnlyEditionSection(item: SuiteAppItemState, isRu: Boolean, locale: Locale) {
    val offlineSize = item.offlineAsset?.sizeBytes?.takeIf { it > 0L }?.let { detailFormatSizeBytes(it, isRu, locale) }

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Text(
            text = stringResource(R.string.suite_detail_edition_title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() }
        )
        DetailCardSurface {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.suite_detail_offline_only_note), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (offlineSize != null) {
                    Text(offlineSize, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(stringResource(R.string.suite_detail_offline_only_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OfflineUpdatesCallout(isRu = isRu)
    }
}

@Composable
private fun EditionSelectorSection(
    item: SuiteAppItemState,
    isRu: Boolean,
    locale: Locale,
    isSwitchingEdition: Boolean,
    onSelectEdition: (AppEdition) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val offlineSize = item.offlineAsset?.sizeBytes?.takeIf { it > 0L }?.let { detailFormatSizeBytes(it, isRu, locale) }
    val standardSize = item.standardAsset?.sizeBytes?.takeIf { it > 0L }?.let { detailFormatSizeBytes(it, isRu, locale) }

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
                    title = detailEditionLabel(AppEdition.OFFLINE),
                    description = detailEditionDescription(AppEdition.OFFLINE, isRu),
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
                    title = detailEditionLabel(AppEdition.STANDARD),
                    description = detailEditionDescription(AppEdition.STANDARD, isRu),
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
        OfflineUpdatesCallout(isRu = isRu)
        if (isSwitchingEdition) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.xxs),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Icon(Icons.Rounded.SwapHoriz, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp).size(DetailInfoIconSize))
                Text(detailEditionSwitchNote(isRu), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4)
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
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sizeLabel != null) {
                    Text(sizeLabel, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (isInstalledEdition) {
                    Surface(shape = RoundedCornerShape(PharosCornerRadius.chip), color = MaterialTheme.colorScheme.surfaceVariant) {
                        Text(
                            text = stringResource(R.string.suite_status_installed),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
                        )
                    }
                }
            }
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5)
        }
    }
}

@Composable
private fun OfflineUpdatesCallout(isRu: Boolean) {
    val colors = PharosTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(DetailControlShape)
            .background(colors.accentSoft)
    ) {
        Box(modifier = Modifier.width(CalloutAccentBarWidth).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(Icons.Rounded.VerifiedUser, null, tint = colors.accentInk, modifier = Modifier.padding(top = 2.dp).size(DetailInfoIconSize))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(detailOfflineUpdatesCalloutTitle(isRu), style = MaterialTheme.typography.titleSmall, color = colors.accentInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detailOfflineUpdatesCalloutBody(isRu), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

@Composable
internal fun DetailInstallPermissionNotice(isRu: Boolean, onRequestInstallPermission: () -> Unit) {
    val haptics = rememberPharosHaptics()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DetailControlShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = rememberDetailHairlineBorder()
    ) {
        Column(modifier = Modifier.padding(PharosSpacing.md), verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Icon(Icons.Rounded.AdminPanelSettings, null, tint = PharosTheme.colors.accentInk, modifier = Modifier.padding(top = 2.dp).size(DetailInfoIconSize))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.suite_error_permission_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.suite_error_permission_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4)
                }
            }
            OutlinedButton(
                onClick = { haptics.tick(); onRequestInstallPermission() },
                shape = DetailControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(if (isRu) "Разрешить установку" else "Allow installs", style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun AppDetailPipelineStageSection(
    stage: InstallStage,
    canRetry: Boolean,
    isRu: Boolean,
    locale: Locale,
    onRetry: () -> Unit,
    onCancelInstall: () -> Unit,
    onLaunchApp: () -> Unit,
    onRequestInstallPermission: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    when (stage) {
        is InstallStage.Downloading,
        InstallStage.VerifyingSha256,
        InstallStage.VerifyingSignature,
        InstallStage.Installing -> InstallPipelinePanel(stage = stage, isRu = isRu, locale = locale, onCancelInstall = onCancelInstall)
        InstallStage.Installed -> InstalledConfirmationPanel(isRu = isRu, onLaunchApp = onLaunchApp)
        is InstallStage.Error -> InstallErrorPanel(
            error = stage,
            canRetry = canRetry,
            isRu = isRu,
            onRetry = { haptics.confirm(); onRetry() },
            onRequestInstallPermission = onRequestInstallPermission
        )
        InstallStage.Idle -> Unit
    }
}

@Composable
private fun InstallPipelinePanel(stage: InstallStage, isRu: Boolean, locale: Locale, onCancelInstall: () -> Unit) {
    val haptics = rememberPharosHaptics()
    val colors = PharosTheme.colors
    val activeIndex = detailPipelineActiveStepIndex(stage)
    val steps = remember(stage, isRu, locale) { detailBuildPipelineSteps(stage, isRu, locale) }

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
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal, fontFeatureSettings = "tnum"),
                        color = when {
                            isActive -> MaterialTheme.colorScheme.onSurface
                            isDone -> colors.success
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (isActive && stage is InstallStage.Downloading) {
                    val progressModifier = Modifier.fillMaxWidth().padding(start = StepIndicatorSize + PharosSpacing.sm).height(ProgressTrackHeight).clip(CircleShape)
                    val fraction = detailDownloadProgressFraction(stage.bytesRead, stage.totalBytes)
                    if (fraction != null) {
                        LinearProgressIndicator(progress = { fraction }, modifier = progressModifier, color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    } else {
                        LinearProgressIndicator(modifier = progressModifier, color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceVariant)
                    }
                }
            }
        }
        DetailFullWidthOutlinedButton(stringResource(R.string.suite_action_cancel)) {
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
            Icon(Icons.Rounded.CheckCircle, null, tint = PharosTheme.colors.success, modifier = Modifier.size(DetailInfoIconSize))
            Text(if (isRu) "Приложение установлено и проверено" else "App verified and installed", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        DetailFullWidthPrimaryButton(stringResource(R.string.suite_action_open)) {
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
            Icon(Icons.Rounded.ErrorOutline, null, tint = iconTint, modifier = Modifier.padding(top = 2.dp).size(DetailInfoIconSize))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(detailInstallErrorTitle(error.messageKey, isRu), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                Text(detailInstallErrorBody(error.messageKey, error.detail, isRu), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            if (isPermissionError) {
                Button(
                    onClick = { haptics.tick(); onRequestInstallPermission() },
                    shape = DetailControlShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(if (isRu) "Разрешить установку" else "Allow installs", style = MaterialTheme.typography.labelLarge, maxLines = 2)
                }
            }
            if (canRetry) {
                val retryLabel = stringResource(R.string.suite_action_retry)
                if (isPermissionError) {
                    OutlinedButton(onClick = onRetry, shape = DetailControlShape, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                        Text(retryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                } else {
                    Button(onClick = onRetry, shape = DetailControlShape, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                        Text(retryLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailTechnicalVerificationExpander(
    item: SuiteAppItemState,
    targetEdition: AppEdition,
    selectedAssetName: String?,
    selectedAssetSize: Long?,
    checksumsAssetName: String?,
    isRu: Boolean,
    locale: Locale
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    var expanded by rememberSaveable(item.entry.id) { mutableStateOf(false) }
    var copiedFingerprint by remember(item.entry.pinnedCertSha256Formatted) { mutableStateOf(false) }

    LaunchedEffect(copiedFingerprint) {
        if (copiedFingerprint) {
            delay(COPIED_RESET_DELAY_MS)
            copiedFingerprint = false
        }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = EXPAND_ANIMATION_MS),
        label = "detailTechnicalVerificationChevron"
    )
    val stateLabel = if (expanded) {
        if (isRu) "Развёрнуто" else "Expanded"
    } else {
        if (isRu) "Свёрнуто" else "Collapsed"
    }
    val assetSummary = remember(selectedAssetName, selectedAssetSize, isRu, locale) {
        when {
            !selectedAssetName.isNullOrBlank() && selectedAssetSize != null && selectedAssetSize > 0L ->
                "$selectedAssetName · ${detailFormatSizeBytes(selectedAssetSize, isRu, locale)}"
            !selectedAssetName.isNullOrBlank() -> selectedAssetName
            else -> if (isRu) "Не опубликован для этой редакции" else "Not published for this edition"
        }
    }
    val checksumSummary = checksumsAssetName ?: if (isRu) {
        "Проверяется по опубликованному файлу контрольных сумм релиза"
    } else {
        "Checked against the published release checksum file"
    }
    val formattedFingerprint = remember(item.entry.pinnedCertSha256Formatted) {
        detailFormatFingerprintLines(item.entry.pinnedCertSha256Formatted)
    }

    DetailCardSurface(padded = false) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .clickable(role = Role.Button) { haptics.tick(); expanded = !expanded }
                .semantics { stateDescription = stateLabel }
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (isRu) "Техническая проверка" else "Technical verification", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    text = if (isRu) "Имя пакета, источник загрузки и отпечаток сертификата подписи" else "Package name, download source, and signing key fingerprint",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(ExpandChevronSize).rotate(chevronRotation))
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(EXPAND_ANIMATION_MS)) + fadeIn(tween(EXPAND_ANIMATION_MS)),
            exit = shrinkVertically(tween(EXPAND_ANIMATION_MS)) + fadeOut(tween(EXPAND_ANIMATION_MS))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(title = stringResource(R.string.suite_detail_package), subtitle = item.entry.packageId, subtitleMaxLines = 6)
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = if (isRu) "Выбранный файл (${detailEditionLabel(targetEdition)})" else "Selected package (${detailEditionLabel(targetEdition)})",
                    subtitle = assetSummary,
                    subtitleMaxLines = 6
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(title = if (isRu) "Файл проверки целостности" else "Integrity checksum file", subtitle = checksumSummary, subtitleMaxLines = 6)
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(title = if (isRu) "Разрешённый источник" else "Allowed source", subtitle = "HTTPS · github.com/$GITHUB_ORG/${item.entry.repoName}", subtitleMaxLines = 6)
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(stringResource(R.string.suite_detail_pinned_cert_label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = DetailControlShape,
                        color = PharosTheme.colors.surfaceSubtle,
                        border = BorderStroke(DetailHairlineWidth, PharosTheme.colors.hairline)
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(PharosSpacing.sm)) {
                            Text(text = formattedFingerprint, style = PharosTextStyles.monoCode, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    TextButton(
                        onClick = {
                            haptics.tick()
                            copyPlainTextToClipboard(context, item.entry.displayName, item.entry.pinnedCertSha256Formatted)
                            copiedFingerprint = true
                        },
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(if (copiedFingerprint) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, modifier = Modifier.size(DetailActionIconSize))
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (copiedFingerprint) stringResource(R.string.suite_snackbar_copied) else stringResource(R.string.suite_action_copy),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private fun copyPlainTextToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
}

internal fun detailEditionLabel(edition: AppEdition): String = when (edition) {
    AppEdition.OFFLINE -> "Offline"
    AppEdition.STANDARD -> "Standard"
}

internal fun detailEditionDescription(edition: AppEdition, isRu: Boolean): String = when (edition) {
    AppEdition.OFFLINE -> if (isRu) "Без доступа в интернет, без сетевых библиотек и фоновых запросов." else "No internet permission, no network libraries, and no background requests."
    AppEdition.STANDARD -> if (isRu) "Добавляет необязательную зашифрованную синхронизацию, сетевые протоколы и проверку обновлений (выключены по умолчанию)." else "Adds optional encrypted sync, network protocols, and update checks (off by default)."
}

internal fun detailOfflineUpdatesCalloutTitle(isRu: Boolean): String =
    if (isRu) "Офлайн-приложения тоже обновляются" else "Offline apps still stay updated"

internal fun detailOfflineUpdatesCalloutBody(isRu: Boolean): String = if (isRu) {
    "У офлайн-версий нет доступа в интернет. PharosSuite сам скачивает обновление, проверяет целостность и подпись файла, а затем передаёт установку Android."
} else {
    "Offline editions have no internet access of their own. PharosSuite downloads the update, checks file integrity and signature, and hands it to Android."
}

internal fun detailEditionSwitchNote(isRu: Boolean): String = if (isRu) {
    "Android переключит редакцию той же или более новой версией с тем же ключом подписи без потери локальных данных."
} else {
    "Android switches editions cleanly on the same or newer version signed by the same key while keeping local data."
}

internal fun detailFormatFingerprintLines(formattedHex: String): String {
    val parts = formattedHex.split(':')
    if (parts.size <= 8) return formattedHex
    return parts.chunked(8).joinToString(separator = "\n") { it.joinToString(separator = ":") }
}

internal fun detailPipelineActiveStepIndex(stage: InstallStage): Int = when (stage) {
    is InstallStage.Downloading -> 0
    InstallStage.VerifyingSha256 -> 1
    InstallStage.VerifyingSignature -> 2
    InstallStage.Installing -> 3
    else -> 0
}

internal fun detailDownloadProgressFraction(bytesRead: Long, totalBytes: Long): Float? =
    if (totalBytes <= 0L) null else (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)

internal fun detailBuildPipelineSteps(stage: InstallStage, isRu: Boolean, locale: Locale = Locale.getDefault()): List<String> {
    val downloadLabel = when {
        stage is InstallStage.Downloading && stage.totalBytes > 0L -> {
            val read = detailFormatSizeBytes(stage.bytesRead, isRu, locale)
            val total = detailFormatSizeBytes(stage.totalBytes, isRu, locale)
            if (isRu) "Скачивание $read / $total" else "Downloading $read / $total"
        }
        stage is InstallStage.Downloading && stage.bytesRead > 0L -> {
            val read = detailFormatSizeBytes(stage.bytesRead, isRu, locale)
            if (isRu) "Скачивание $read" else "Downloading $read"
        }
        else -> if (isRu) "Скачивание файла" else "Download file"
    }
    return listOf(
        downloadLabel,
        if (isRu) "Проверка целостности файла" else "Check file integrity",
        if (isRu) "Проверка подписи файла" else "Check file signature",
        if (isRu) "Установка системой Android" else "Android system install"
    )
}

internal fun detailInstallErrorTitle(kind: InstallErrorKind, isRu: Boolean): String = when (kind) {
    InstallErrorKind.PERMISSION_REQUIRED -> if (isRu) "Нужно разрешение на установку" else "Install permission required"
    InstallErrorKind.MISSING_ASSET -> if (isRu) "Файл установки не найден" else "Installer file not found"
    InstallErrorKind.MISSING_CHECKSUMS -> if (isRu) "Нет данных для проверки" else "Verification data missing"
    InstallErrorKind.HASH_MISMATCH -> if (isRu) "Проверка целостности не пройдена" else "File integrity check failed"
    InstallErrorKind.SIGNATURE_MISMATCH -> if (isRu) "Подпись файла не совпадает" else "File signature mismatch"
    InstallErrorKind.DOWNGRADE_REJECTED -> if (isRu) "Версия ниже установленной" else "Older version rejected"
    InstallErrorKind.OFFLINE_HAS_INTERNET -> if (isRu) "Неожиданный доступ к сети" else "Unexpected network access"
    InstallErrorKind.NETWORK_ERROR -> if (isRu) "Загрузка прервана" else "Download interrupted"
    InstallErrorKind.BLOCKED_URL -> if (isRu) "Источник загрузки заблокирован" else "Download source blocked"
    InstallErrorKind.INSTALL_FAILED -> if (isRu) "Установка не завершена" else "Installation failed"
    InstallErrorKind.CANCELLED -> if (isRu) "Установка отменена" else "Install cancelled"
}

internal fun detailInstallErrorBody(kind: InstallErrorKind, detail: String, isRu: Boolean): String = when (kind) {
    InstallErrorKind.PERMISSION_REQUIRED -> if (isRu) "Разрешите PharosSuite установку приложений, чтобы Android мог применять проверенные обновления." else "Allow PharosSuite to install apps so Android can apply verified updates."
    InstallErrorKind.MISSING_ASSET -> if (isRu) "В текущем релизе нет файла для выбранной редакции. Попробуйте обновить каталог позже или открыть страницу релиза." else "This release does not include a file for the selected edition yet. Refresh the catalog later or open the release page."
    InstallErrorKind.MISSING_CHECKSUMS -> if (isRu) "В этом релизе нет проверочного файла целостности, поэтому установка остановлена до проверки подлинности." else "This release is missing its integrity verification file, so installation was stopped before verification."
    InstallErrorKind.HASH_MISMATCH -> if (isRu) "Загруженный файл не прошёл проверку целостности и был удалён. Попробуйте скачать его ещё раз." else "The downloaded file failed the file integrity check and was deleted. Try downloading it again."
    InstallErrorKind.SIGNATURE_MISMATCH -> if (isRu) "Подпись файла не совпала с официальным ключом. Файл удалён и не передан системе Android." else "The file signature did not match the official release key. The file was deleted and was not installed."
    InstallErrorKind.DOWNGRADE_REJECTED -> if (isRu) "Android не позволяет установить сборку с меньшим номером версии поверх установленного приложения." else "Android does not allow installing a lower version over the currently installed app."
    InstallErrorKind.OFFLINE_HAS_INTERNET -> if (isRu) "Офлайн-версия неожиданно запросила доступ к интернету и была заблокирована до установки." else "The offline build unexpectedly requested internet access and was blocked before installation."
    InstallErrorKind.NETWORK_ERROR -> if (isRu) "Соединение оборвалось до завершения загрузки. Попробуйте ещё раз." else "The connection dropped before the file finished downloading. Try again."
    InstallErrorKind.BLOCKED_URL -> if (isRu) "Адрес загрузки не входит в список разрешённых источников и был отклонён." else "The download address is outside the allowed release sources and was rejected."
    InstallErrorKind.INSTALL_FAILED -> {
        val safeDetail = detailSanitizeErrorDetail(detail)
        when {
            safeDetail.isNotEmpty() && isRu -> "Ошибка установки: $safeDetail"
            safeDetail.isNotEmpty() -> "Install failed: $safeDetail"
            isRu -> "Во время проверки или установки произошла ошибка."
            else -> "Something went wrong during verification or installation."
        }
    }
    InstallErrorKind.CANCELLED -> if (isRu) "Установка была отменена до завершения." else "Installation was cancelled before finishing."
}

internal fun detailSanitizeErrorDetail(raw: String, maxChars: Int = MAX_ERROR_DETAIL_CHARS): String {
    if (raw.isBlank()) return ""
    val cleaned = buildString(minOf(raw.length, maxChars)) {
        var lastWasSpace = true
        for (ch in raw) {
            if (length >= maxChars) break
            if (ch == '\r' || ch == '\n' || ch == '\t' || ch == ' ') {
                if (!lastWasSpace) {
                    append(' ')
                    lastWasSpace = true
                }
            } else if (!ch.isISOControl() && ch !in '\u202A'..'\u202E' && ch !in '\u2066'..'\u2069' && ch != '\uFEFF') {
                append(ch)
                lastWasSpace = false
            }
        }
    }.trim()
    return if (cleaned.contains("/data/") || cleaned.contains(":\\") || cleaned.contains("Exception")) "" else cleaned
}
