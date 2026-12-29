package team.pharos.design.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import team.pharos.design.R
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private val UpdateCheckIntervalOptions = listOf(0, 7, 14, 21, 30)
private val ProgressIndicatorSize = 20.dp
private val ProgressIndicatorStroke = 2.dp
private val TrailingIconSize = 20.dp
private val ExternalLinkIconSize = 18.dp
private val DialogBorderWidth = 0.5.dp
private val ChangelogMaxHeight = 280.dp
private val DividerThickness = 0.5.dp
private val DialogShape = RoundedCornerShape(PharosCornerRadius.sheet)
private val ActionShape = RoundedCornerShape(PharosCornerRadius.control)

/**
 * Reusable Updates settings section styled with Pharos grouped rows.
 *
 * In the offline edition, displays an honest read-only notice with no network controls.
 * In the standard edition, provides an interval selector, manual check trigger,
 * link to GitHub Releases, and a calm one-line privacy caption.
 */
@Composable
fun PharosUpdatesSettingsSection(
    isOfflineEdition: Boolean,
    intervalDays: Int,
    lastCheckedMillis: Long,
    isChecking: Boolean,
    statusMessage: String?,
    onIntervalChange: (Int) -> Unit,
    onCheckNow: () -> Unit,
    onOpenReleasesPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sectionTitle = stringResource(R.string.pharos_updates_section)

    if (isOfflineEdition) {
        PharosGroupedSection(
            title = sectionTitle,
            modifier = modifier
        ) {
            PharosListRow(
                title = stringResource(R.string.pharos_updates_auto_check),
                subtitle = stringResource(R.string.pharos_updates_offline_desc),
                singleLineTitle = false,
                subtitleMaxLines = 6
            )
        }
        return
    }

    val haptics = rememberPharosHaptics()
    var intervalMenuExpanded by remember { mutableStateOf(false) }
    val lastCheckedText = rememberFormattedTimestamp(lastCheckedMillis)
    val checkRowSubtitle = resolveUpdateCheckSubtitle(statusMessage, lastCheckedText)

    PharosGroupedSection(
        title = sectionTitle,
        footer = stringResource(R.string.pharos_updates_privacy_note),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            PharosListRow(
                title = stringResource(R.string.pharos_updates_auto_check),
                meta = stringResource(intervalLabelRes(intervalDays)),
                singleLineTitle = false,
                subtitleMaxLines = 6,
                onClick = {
                    haptics.tick()
                    intervalMenuExpanded = true
                },
                trailing = {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
            )

            DropdownMenu(
                expanded = intervalMenuExpanded,
                onDismissRequest = { intervalMenuExpanded = false }
            ) {
                UpdateCheckIntervalOptions.forEach { optionDays ->
                    val isSelected = optionDays == intervalDays
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(intervalLabelRes(optionDays)),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) {
                                    PharosTheme.colors.accentInk
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.accentInk,
                                    modifier = Modifier.size(ExternalLinkIconSize)
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            intervalMenuExpanded = false
                            if (!isSelected) {
                                haptics.tick()
                                onIntervalChange(optionDays)
                            }
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            .semantics { selected = isSelected }
                    )
                }
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = if (isChecking) {
                stringResource(R.string.pharos_updates_checking)
            } else {
                stringResource(R.string.pharos_updates_check_now)
            },
            subtitle = checkRowSubtitle,
            singleLineTitle = false,
            subtitleMaxLines = 6,
            titleColor = if (isChecking) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                PharosTheme.colors.accentInk
            },
            onClick = if (isChecking) {
                null
            } else {
                {
                    haptics.confirm()
                    onCheckNow()
                }
            },
            trailing = {
                if (isChecking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(ProgressIndicatorSize),
                        strokeWidth = ProgressIndicatorStroke,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                }
            }
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = stringResource(R.string.pharos_updates_open_releases),
            singleLineTitle = false,
            subtitleMaxLines = 6,
            onClick = {
                haptics.tick()
                onOpenReleasesPage()
            },
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ExternalLinkIconSize)
                )
            }
        )
    }
}

/**
 * Pure Compose update dialog showing installed vs latest version, release date,
 * and scrollable plain-text release notes with no WebView or remote media loads.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PharosUpdateChangelogDialog(
    currentVersion: String,
    releaseTitle: String,
    releaseVersion: String,
    publishedAt: String,
    changelogText: String,
    onOpenRelease: () -> Unit,
    onSkipVersion: () -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val releaseDate = remember(publishedAt) { extractReleaseDate(publishedAt) }
    val cleanReleaseTitle = remember(releaseTitle) { releaseTitle.trim() }
    val cleanChangelog = remember(changelogText) { changelogText.trim() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DialogShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(DialogBorderWidth, PharosTheme.colors.hairline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(PharosSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Text(
                        text = stringResource(R.string.pharos_updates_dialog_title),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() }
                    )
                    if (cleanReleaseTitle.isNotEmpty()) {
                        Text(
                            text = cleanReleaseTitle,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.pharos_updates_dialog_current_latest,
                            currentVersion,
                            releaseVersion
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (releaseDate.isNotEmpty()) {
                        Text(
                            text = releaseDate,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (cleanChangelog.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = DividerThickness,
                        color = PharosTheme.colors.hairline
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = ChangelogMaxHeight)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = cleanChangelog,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = PharosSpacing.xxs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Button(
                        onClick = {
                            haptics.confirm()
                            onOpenRelease()
                        },
                        shape = ActionShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.pharos_updates_dialog_open),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        TextButton(
                            onClick = {
                                haptics.tick()
                                onSkipVersion()
                            },
                            modifier = Modifier.defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.pharos_updates_dialog_skip),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = {
                                haptics.tick()
                                onDismiss()
                            },
                            modifier = Modifier.defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                        ) {
                            Text(
                                text = stringResource(R.string.pharos_updates_dialog_close),
                                style = MaterialTheme.typography.labelLarge,
                                color = PharosTheme.colors.accentInk
                            )
                        }
                    }
                }
            }
        }
    }
}

@StringRes
private fun intervalLabelRes(intervalDays: Int): Int = when (intervalDays) {
    7 -> R.string.pharos_updates_interval_7
    14 -> R.string.pharos_updates_interval_14
    21 -> R.string.pharos_updates_interval_21
    30 -> R.string.pharos_updates_interval_30
    else -> R.string.pharos_updates_interval_off
}

@Composable
private fun rememberFormattedTimestamp(millis: Long): String {
    val configuration = LocalConfiguration.current
    val locale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    val neverLabel = stringResource(R.string.pharos_updates_last_checked_never)
    return remember(millis, locale, neverLabel) {
        if (millis <= 0L) {
            neverLabel
        } else {
            runCatching {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
                    .format(Date(millis))
            }.getOrDefault(neverLabel)
        }
    }
}

internal fun resolveUpdateCheckSubtitle(
    statusMessage: String?,
    lastCheckedText: String
): String = statusMessage?.trim()?.takeIf { it.isNotEmpty() } ?: lastCheckedText

internal fun extractReleaseDate(publishedAt: String): String {
    val trimmed = publishedAt.trim()
    if (trimmed.isEmpty()) return ""
    val tIndex = trimmed.indexOf('T')
    if (tIndex > 0) return trimmed.substring(0, tIndex)
    val spaceIndex = trimmed.indexOf(' ')
    if (spaceIndex > 0) return trimmed.substring(0, spaceIndex)
    return trimmed
}
