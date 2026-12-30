package team.pharos.suite.ui

import android.graphics.drawable.Drawable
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.suite.R
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseParser
import team.pharos.sync.update.SemVerComparator

internal const val CHANGELOG_MAX_DISPLAY_CHARS = 8_000
internal const val CHANGELOG_PREVIEW_MAX_CHARS = 180
internal const val CHANGELOG_ALLOWED_GITHUB_HOST = "github.com"
internal const val CHANGELOG_ALLOWED_GITHUB_ORG = "team-ph4r0s"
private const val CHANGELOG_MAX_URL_LENGTH = 512
private const val BYTES_PER_MIB = 1024.0 * 1024.0

private val HairlineWidth = 0.5.dp
private val BadgeShape = RoundedCornerShape(6.dp)
private val SheetControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SingleCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val TopCardShape = RoundedCornerShape(topStart = PharosCornerRadius.surface, topEnd = PharosCornerRadius.surface)
private val BottomCardShape = RoundedCornerShape(bottomStart = PharosCornerRadius.surface, bottomEnd = PharosCornerRadius.surface)
private val MiddleCardShape = RoundedCornerShape(0.dp)
private val RowPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
private val SheetButtonPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)
private val BadgePadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
private val BlockSpacing = Arrangement.spacedBy(6.dp)
private val TightSpacing = Arrangement.spacedBy(2.dp)
private val MetaSpacing = Arrangement.spacedBy(PharosSpacing.xs)
private val FlowRowSpacing = Arrangement.spacedBy(4.dp)
private val SheetSpacing = Arrangement.spacedBy(PharosSpacing.md)
private val HeadingModifier = Modifier.semantics { heading() }

private val URI_TOKEN_REGEX = Regex("(?i)\\b(?:https?|ftp|file|content|intent|javascript|vbscript|data|mailto):[^\\s)\\]\"'<>`]+")
private val WINDOWS_DRIVE_PATH_REGEX = Regex("(?i)(?:^|(?<=[\\s(\\[\"'`]))[a-z]:[/\\\\][^\\s)\\]\"'<>`]+")
private val UNC_PATH_REGEX = Regex("(?:^|(?<=[\\s(\\[\"'`]))\\\\\\\\[A-Za-z0-9._-]+\\\\[^\\s)\\]\"'<>`]+")
private val UNIX_LOCAL_PATH_REGEX = Regex(
    "(?:^|(?<=[\\s(\\[\"'`]))(?:~/[^\\s)\\]\"'<>`]+|/(?:Users|home|root|var|private|etc|tmp|opt|mnt|sdcard|storage|data/(?:data|user|local))/[^\\s)\\]\"'<>`]+)"
)
private val REPO_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")
private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")
private val TRAILING_LINE_SPACES_REGEX = Regex("(?m)[ \\t]+$")
private val EXCESS_BLANK_LINES_REGEX = Regex("\\n{3,}")

@Immutable
internal data class ChangelogEntry(
    val key: String,
    val app: SuiteAppEntry,
    val release: GitHubReleaseInfo
)

@Immutable
internal sealed interface ChangelogBlock {
    @Immutable data class Heading(val text: String, val level: Int) : ChangelogBlock
    @Immutable data class Bullet(val marker: String, val text: String) : ChangelogBlock
    @Immutable data class Paragraph(val text: String) : ChangelogBlock
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChangelogReleaseRowItem(
    entry: ChangelogEntry,
    isRu: Boolean,
    activeLocale: Locale,
    isFirst: Boolean,
    isLast: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val cardShape = remember(isFirst, isLast) {
        when {
            isFirst && isLast -> SingleCardShape
            isFirst -> TopCardShape
            isLast -> BottomCardShape
            else -> MiddleCardShape
        }
    }
    val border = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HairlineWidth, colors.hairline) else null
    }
    val tagDisplay = remember(entry.release.tagName) { formatChangelogVersionTag(entry.release.tagName) }
    val formattedDate = remember(entry.release.publishedAtIso, isRu, activeLocale) {
        formatChangelogPublishedDate(entry.release.publishedAtIso, isRu, activeLocale)
    }
    val sizesSummary = remember(entry.app, entry.release.assets, isRu, activeLocale) {
        formatChangelogApkSizesSummary(entry.app, entry.release, isRu, activeLocale)
    }
    val previewText = remember(entry.release.sanitizedChangelog) {
        buildChangelogPreviewSnippet(entry.release.sanitizedChangelog)
    }
    val metaLine = remember(formattedDate, sizesSummary) {
        listOf(formattedDate, sizesSummary).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    val titleStyle = MaterialTheme.typography.titleSmall
    val tabularTitleStyle = remember(titleStyle) { titleStyle.copy(fontFeatureSettings = "tnum") }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = cardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(RowPadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SuiteUpdatesAppIcon(entry = entry.app, size = 36.dp, cornerRadius = 9.dp)
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                Column(modifier = Modifier.weight(1f), verticalArrangement = TightSpacing) {
                    FlowRow(horizontalArrangement = MetaSpacing, verticalArrangement = FlowRowSpacing) {
                        Text(entry.app.displayName, style = tabularTitleStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (tagDisplay.isNotEmpty()) ChangelogVersionBadge(label = tagDisplay, emphasized = isFirst)
                    }
                    if (metaLine.isNotEmpty()) {
                        Text(metaLine, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (previewText.isNotEmpty()) {
                        Text(previewText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = if (isRu) "Открыть описание версии" else "Open release notes",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (!isLast) PharosInsetDivider(startIndent = PharosSpacing.md)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChangelogViewerSheet(
    entry: ChangelogEntry,
    isRu: Boolean,
    activeLocale: Locale,
    onDismiss: () -> Unit,
    onOpenGitHub: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isLargeFont = LocalDensity.current.fontScale >= UPDATES_LARGE_FONT_SCALE_THRESHOLD
    val tagDisplay = remember(entry.release.tagName) { formatChangelogVersionTag(entry.release.tagName) }
    val formattedDate = remember(entry.release.publishedAtIso, isRu, activeLocale) {
        formatChangelogPublishedDate(entry.release.publishedAtIso, isRu, activeLocale)
    }
    val sizesSummary = remember(entry.app, entry.release.assets, isRu, activeLocale) {
        formatChangelogApkSizesSummary(entry.app, entry.release, isRu, activeLocale)
    }
    val changelogBlocks = remember(entry.release.sanitizedChangelog) {
        parseChangelogBlocks(entry.release.sanitizedChangelog)
    }
    val safeGitHubUrl = remember(entry.release.htmlUrl) { validateChangelogGitHubUrl(entry.release.htmlUrl) }
    val closeLabel = stringResource(R.string.suite_action_close)
    val titleStyle = MaterialTheme.typography.titleMedium
    val boldTitleStyle = remember(titleStyle) { titleStyle.copy(fontWeight = FontWeight.SemiBold) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = PharosSpacing.lg)
                .padding(bottom = PharosSpacing.lg),
            verticalArrangement = SheetSpacing
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SuiteUpdatesAppIcon(entry = entry.app, size = 42.dp, cornerRadius = 10.dp)
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                Column(modifier = Modifier.weight(1f), verticalArrangement = TightSpacing) {
                    Text(entry.app.displayName, style = boldTitleStyle, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = HeadingModifier)
                    FlowRow(horizontalArrangement = MetaSpacing, verticalArrangement = FlowRowSpacing) {
                        if (tagDisplay.isNotEmpty()) ChangelogVersionBadge(label = tagDisplay, emphasized = true)
                        if (formattedDate.isNotEmpty()) {
                            Text(formattedDate, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                    Icon(Icons.Rounded.Close, contentDescription = closeLabel, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            FlowRow(horizontalArrangement = MetaSpacing, verticalArrangement = BlockSpacing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = FlowRowSpacing) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = PharosTheme.colors.success, modifier = Modifier.size(16.dp))
                    Text(if (isRu) "Проверенный релиз" else "Verified release", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (sizesSummary.isNotEmpty()) {
                    Text(sizesSummary, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }

            HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .widthIn(max = 620.dp),
                verticalArrangement = MetaSpacing
            ) {
                if (changelogBlocks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.suite_detail_no_release_notes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    ChangelogMarkdownBody(blocks = changelogBlocks)
                }
            }

            ChangelogSheetFooterActions(
                safeGitHubUrl = safeGitHubUrl,
                openGitHubLabel = if (isRu) "Открыть на GitHub" else "Open on GitHub",
                closeLabel = closeLabel,
                isLargeFont = isLargeFont,
                onDismiss = onDismiss,
                onOpenGitHub = onOpenGitHub
            )
        }
    }
}

@Composable
private fun ChangelogSheetFooterActions(
    safeGitHubUrl: String?,
    openGitHubLabel: String,
    closeLabel: String,
    isLargeFont: Boolean,
    onDismiss: () -> Unit,
    onOpenGitHub: (String) -> Unit
) {
    val openButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        if (safeGitHubUrl != null) {
            Button(
                onClick = { onOpenGitHub(safeGitHubUrl) },
                shape = SheetControlShape,
                contentPadding = SheetButtonPadding,
                modifier = buttonModifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(openGitHubLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
    val closeButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        OutlinedButton(
            onClick = onDismiss,
            shape = SheetControlShape,
            contentPadding = SheetButtonPadding,
            modifier = buttonModifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(closeLabel, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }

    if (isLargeFont || safeGitHubUrl == null) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = MetaSpacing) {
            openButton(Modifier.fillMaxWidth())
            closeButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = MetaSpacing) {
            closeButton(Modifier.weight(1f))
            openButton(Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ChangelogVersionBadge(label: String, modifier: Modifier = Modifier, emphasized: Boolean = false) {
    val colors = PharosTheme.colors
    UpdatesPillBadge(
        label = label,
        containerColor = if (emphasized) colors.accentSoft else colors.surfaceSubtle,
        contentColor = if (emphasized) colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
        tabular = true,
        modifier = modifier
    )
}

@Composable
internal fun UpdatesEditionBadge(label: String, isOffline: Boolean, modifier: Modifier = Modifier) {
    val colors = PharosTheme.colors
    UpdatesPillBadge(
        label = label,
        containerColor = if (isOffline) colors.accentSoft else colors.surfaceSubtle,
        contentColor = if (isOffline) colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
        tabular = false,
        modifier = modifier
    )
}

@Composable
private fun UpdatesPillBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    tabular: Boolean,
    modifier: Modifier = Modifier
) {
    val baseStyle = MaterialTheme.typography.labelSmall
    val style = remember(baseStyle, tabular) { if (tabular) baseStyle.copy(fontFeatureSettings = "tnum") else baseStyle }
    Box(
        modifier = modifier.clip(BadgeShape).background(containerColor).padding(BadgePadding),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = style, color = contentColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun SuiteUpdatesAppIcon(entry: SuiteAppEntry, size: Dp, cornerRadius: Dp, modifier: Modifier = Modifier) {
    val shape: Shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val baseModifier = modifier.size(size).clip(shape).border(HairlineWidth, MaterialTheme.colorScheme.outlineVariant, shape)

    if (entry.id == SuiteCatalog.HUB.id) {
        val context = LocalContext.current
        val sizePx = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
        val bitmap: ImageBitmap? = remember(entry.iconResId, sizePx) {
            runCatching {
                val drawable: Drawable = ContextCompat.getDrawable(context, entry.iconResId) ?: return@runCatching null
                drawable.toBitmap(width = sizePx, height = sizePx).asImageBitmap()
            }.getOrNull()
        }
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = baseModifier)
        } else {
            val fallbackColor = remember(entry.accentHex) { Color(entry.accentHex) }
            Box(modifier = baseModifier.background(fallbackColor), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.56f))
            }
        }
    } else {
        Image(painter = painterResource(id = entry.iconResId), contentDescription = null, contentScale = ContentScale.Crop, modifier = baseModifier)
    }
}

@Composable
private fun ChangelogMarkdownBody(blocks: List<ChangelogBlock>) {
    val codeBg = PharosTheme.colors.surfaceSubtle
    val primaryColor = MaterialTheme.colorScheme.onSurface
    val bodyStyle = MaterialTheme.typography.bodyMedium
    val subheadingStyle = remember(bodyStyle) { bodyStyle.copy(fontWeight = FontWeight.SemiBold) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = BlockSpacing) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is ChangelogBlock.Heading -> Text(
                    text = remember(block.text, codeBg) { formatInlineChangelogMarkdown(block.text, codeBg) },
                    style = if (block.level <= 2) MaterialTheme.typography.titleSmall else subheadingStyle,
                    color = primaryColor,
                    modifier = Modifier.padding(top = if (index > 0) PharosSpacing.xxs else 0.dp)
                )
                is ChangelogBlock.Bullet -> Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    Text(
                        text = block.marker,
                        style = bodyStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = PharosSpacing.xs)
                    )
                    Text(
                        text = remember(block.text, codeBg) { formatInlineChangelogMarkdown(block.text, codeBg) },
                        style = bodyStyle,
                        color = primaryColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                is ChangelogBlock.Paragraph -> Text(
                    text = remember(block.text, codeBg) { formatInlineChangelogMarkdown(block.text, codeBg) },
                    style = bodyStyle,
                    color = primaryColor
                )
            }
        }
    }
}

internal fun aggregateChangelogEntries(uiState: SuiteUiState): List<ChangelogEntry> {
    val itemStates = buildList {
        uiState.hubState?.let(::add)
        addAll(uiState.apps)
    }
    val filterId = uiState.selectedChangelogAppId
    val entries = ArrayList<ChangelogEntry>()

    for (item in itemStates) {
        if (filterId != null && item.entry.id != filterId) continue
        val releases = if (item.recentReleases.isNotEmpty()) item.recentReleases else listOfNotNull(item.latestRelease)
        val seenTags = HashSet<String>()
        for (release in releases) {
            if (seenTags.add(release.tagName)) {
                entries.add(ChangelogEntry("${item.entry.id}:${release.tagName}", item.entry, release))
            }
        }
    }

    return entries.sortedWith { left, right ->
        val dateCompare = right.release.publishedAtIso.compareTo(left.release.publishedAtIso)
        if (dateCompare != 0) {
            dateCompare
        } else {
            val leftVer = SemVerComparator.parseSemVer(left.release.versionName)
            val rightVer = SemVerComparator.parseSemVer(right.release.versionName)
            val verCompare = if (leftVer != null && rightVer != null) {
                rightVer.compareTo(leftVer)
            } else {
                right.release.tagName.compareTo(left.release.tagName)
            }
            if (verCompare != 0) verCompare else left.app.displayName.compareTo(right.app.displayName)
        }
    }
}

internal fun stripChangelogControlAndBidiChars(input: String): String {
    if (input.isEmpty()) return ""
    val out = StringBuilder(input.length)
    var index = 0
    while (index < input.length) {
        val ch = input[index]
        if (ch == '\r') {
            out.append('\n')
            index += if (index + 1 < input.length && input[index + 1] == '\n') 2 else 1
            continue
        }
        val code = ch.code
        if (code == 0x2028 || code == 0x2029) {
            out.append('\n')
            index++
            continue
        }
        val isControl = (code < 0x20 && ch != '\n' && ch != '\t') || code in 0x7F..0x9F
        val isBidiOrZeroWidth = code == 0x061C || code in 0x200B..0x200F ||
            code in 0x202A..0x202E || code in 0x2066..0x2069 || code == 0xFEFF
        if (!isControl && !isBidiOrZeroWidth) out.append(ch)
        index++
    }
    return out.toString()
}

internal fun validateChangelogGitHubUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.length > CHANGELOG_MAX_URL_LENGTH) return null
    if (stripChangelogControlAndBidiChars(trimmed) != trimmed) return null
    if (trimmed.any { it.isWhitespace() || it == '\\' }) return null

    val lower = trimmed.lowercase(Locale.ROOT)
    if ("%2e" in lower || "%2f" in lower || "%5c" in lower || "%00" in lower || "%0a" in lower || "%0d" in lower) {
        return null
    }
    val uri = try { URI(trimmed) } catch (_: URISyntaxException) { return null }
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (!uri.host.equals(CHANGELOG_ALLOWED_GITHUB_HOST, ignoreCase = true)) return null
    if (uri.rawUserInfo != null || uri.port != -1 || uri.rawQuery != null || uri.rawFragment != null) return null

    val rawPath = uri.rawPath ?: return null
    if ("//" in rawPath || ".." in rawPath) return null
    val segments = rawPath.split('/').filter { it.isNotEmpty() }
    if (segments.size < 2 || !segments[0].equals(CHANGELOG_ALLOWED_GITHUB_ORG, ignoreCase = true)) return null
    if (!REPO_SEGMENT_REGEX.matches(segments[1]) || segments.any { it == "." || it == ".." }) return null

    return "https://$CHANGELOG_ALLOWED_GITHUB_HOST$rawPath"
}

internal fun sanitizeChangelogDisplayText(raw: String, maxChars: Int = CHANGELOG_MAX_DISPLAY_CHARS): String {
    if (raw.isEmpty() || maxChars <= 0) return ""
    var cleaned = GitHubReleaseParser.sanitizeChangelog(stripChangelogControlAndBidiChars(raw))
    cleaned = sanitizeUriTokens(cleaned)
    cleaned = WINDOWS_DRIVE_PATH_REGEX.replace(cleaned, "")
    cleaned = UNC_PATH_REGEX.replace(cleaned, "")
    cleaned = UNIX_LOCAL_PATH_REGEX.replace(cleaned, "")
    cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ")
    cleaned = TRAILING_LINE_SPACES_REGEX.replace(cleaned, "")
    cleaned = EXCESS_BLANK_LINES_REGEX.replace(cleaned, "\n\n")
    return truncateSafely(cleaned.trim(), maxChars)
}

internal fun parseChangelogBlocks(raw: String): List<ChangelogBlock> {
    val sanitized = sanitizeChangelogDisplayText(raw)
    if (sanitized.isBlank()) return emptyList()
    val blocks = ArrayList<ChangelogBlock>()
    val paragraphBuffer = StringBuilder()

    fun flushParagraph() {
        val text = paragraphBuffer.toString().trim()
        if (text.isNotEmpty()) blocks.add(ChangelogBlock.Paragraph(text))
        paragraphBuffer.clear()
    }

    for (rawLine in sanitized.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty()) {
            flushParagraph()
            continue
        }
        val hashes = line.takeWhile { it == '#' }.length
        if (hashes in 1..6 && line.length > hashes && line[hashes] == ' ') {
            flushParagraph()
            line.substring(hashes + 1).trim().takeIf { it.isNotEmpty() }?.let {
                blocks.add(ChangelogBlock.Heading(it, hashes))
            }
            continue
        }
        if ((line.startsWith("- ") || line.startsWith("* ") || line.startsWith("+ ")) && line.length > 2) {
            flushParagraph()
            line.substring(2).trim().takeIf { it.isNotEmpty() }?.let {
                blocks.add(ChangelogBlock.Bullet("•", it))
            }
            continue
        }
        val orderedMatch = parseOrderedListPrefix(line)
        if (orderedMatch != null) {
            flushParagraph()
            blocks.add(ChangelogBlock.Bullet(orderedMatch.first, orderedMatch.second))
            continue
        }
        if (paragraphBuffer.isNotEmpty()) paragraphBuffer.append(' ')
        paragraphBuffer.append(line)
    }
    flushParagraph()
    return blocks
}

internal fun buildChangelogPreviewSnippet(raw: String, maxChars: Int = CHANGELOG_PREVIEW_MAX_CHARS): String {
    val blocks = parseChangelogBlocks(raw)
    if (blocks.isEmpty()) return ""
    val preferred = blocks.firstOrNull { it !is ChangelogBlock.Heading } ?: blocks.first()
    val text = when (preferred) {
        is ChangelogBlock.Heading -> preferred.text
        is ChangelogBlock.Bullet -> preferred.text
        is ChangelogBlock.Paragraph -> preferred.text
    }
    return truncateSafely(text.replace("**", "").replace("`", "").trim(), maxChars)
}

internal fun formatChangelogVersionTag(raw: String): String {
    val trimmed = stripChangelogControlAndBidiChars(raw).trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.startsWith("v") || trimmed.startsWith("V")) trimmed else "v$trimmed"
}

internal fun formatChangelogPublishedDate(
    publishedAtIso: String,
    isRu: Boolean,
    systemLocale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneOffset.UTC
): String {
    val trimmed = stripChangelogControlAndBidiChars(publishedAtIso).trim()
    if (trimmed.isEmpty()) return ""
    val locale = resolveUpdatesFormattingLocale(isRu = isRu, systemLocale = systemLocale)
    val localDate = parseIsoLocalDate(trimmed, zoneId) ?: return trimmed.substringBefore('T')
    return runCatching {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(localDate)
    }.getOrDefault(localDate.toString())
}

internal fun formatChangelogApkSizesSummary(
    entry: SuiteAppEntry,
    release: GitHubReleaseInfo,
    isRu: Boolean,
    systemLocale: Locale = Locale.getDefault()
): String = buildList(2) {
    if (entry.supportsOfflineEdition) {
        entry.resolveApkAsset(release, AppEdition.OFFLINE)?.takeIf { it.sizeBytes > 0L }?.let { asset ->
            add("${formatUpdatesEditionLabel(AppEdition.OFFLINE, isRu)}: ${formatChangelogMegabytes(asset.sizeBytes, isRu, systemLocale)}")
        }
    }
    if (entry.supportsStandardEdition) {
        entry.resolveApkAsset(release, AppEdition.STANDARD)?.takeIf { it.sizeBytes > 0L }?.let { asset ->
            add("${formatUpdatesEditionLabel(AppEdition.STANDARD, isRu)}: ${formatChangelogMegabytes(asset.sizeBytes, isRu, systemLocale)}")
        }
    }
}.joinToString(" · ")

internal fun formatChangelogMegabytes(
    bytes: Long,
    isRu: Boolean,
    systemLocale: Locale = Locale.getDefault()
): String {
    val locale = resolveUpdatesFormattingLocale(isRu = isRu, systemLocale = systemLocale)
    return String.format(locale, "%.1f %s", bytes.coerceAtLeast(0L) / BYTES_PER_MIB, if (isRu) "МБ" else "MB")
}

private fun parseIsoLocalDate(trimmed: String, zoneId: ZoneId): LocalDate? =
    runCatching { Instant.parse(trimmed).atZone(zoneId).toLocalDate() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(trimmed).atZoneSameInstant(zoneId).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDate.parse(trimmed) }.getOrNull()

private fun parseOrderedListPrefix(line: String): Pair<String, String>? {
    val digits = line.takeWhile { it in '0'..'9' }.length
    if (digits !in 1..3 || line.length <= digits + 2 || line[digits] != '.' || line[digits + 1] != ' ') return null
    val content = line.substring(digits + 2).trim()
    return if (content.isEmpty()) null else "${line.substring(0, digits)}." to content
}

private fun sanitizeUriTokens(input: String): String = URI_TOKEN_REGEX.replace(input) { match ->
    val rawToken = match.value
    val trimmed = rawToken.trimEnd('.', ',', ';', ':', ')', ']', '!', '?')
    val trailing = rawToken.substring(trimmed.length)
    val safeUrl = validateChangelogGitHubUrl(trimmed)
    if (safeUrl != null) "$safeUrl$trailing" else ""
}

private fun truncateSafely(input: String, maxChars: Int): String {
    if (input.length <= maxChars) return input
    val end = if (maxChars > 0 && Character.isHighSurrogate(input[maxChars - 1])) maxChars - 1 else maxChars
    return input.substring(0, end)
}

private fun formatInlineChangelogMarkdown(input: String, codeBackground: Color): AnnotatedString =
    buildAnnotatedString {
        var index = 0
        while (index < input.length) {
            if (input[index] == '*' && index + 1 < input.length && input[index + 1] == '*') {
                val close = input.indexOf("**", index + 2)
                if (close > index + 2) {
                    val start = length
                    append(input.substring(index + 2, close))
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, length)
                    index = close + 2
                    continue
                }
            }
            if (input[index] == '`') {
                val close = input.indexOf('`', index + 1)
                if (close > index + 1) {
                    val start = length
                    append(input.substring(index + 1, close))
                    addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground), start, length)
                    index = close + 1
                    continue
                }
            }
            append(input[index++])
        }
    }
