package team.pharos.notes.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.CalloutKind
import team.pharos.notes.core.MarkdownBlock
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.TableAlignment

private val PreviewHairlineWidth = 0.5.dp
private val PreviewIndentStep = 22.dp
private const val PREVIEW_MAX_INDENT_LEVEL = 6
private val PreviewCalloutRailWidth = 3.dp
private val PreviewTableCellMinWidth = 104.dp
private val PreviewTableCellMaxWidth = 220.dp
private val PreviewBodyLineHeight = 25.sp
private const val COPIED_RESET_DELAY_MS = 1_800L
private const val MAX_INLINE_LINK_LABEL_CHARS = 512
private const val MAX_INLINE_LINK_URL_CHARS = 2_048

private val InlineHexColorRegex = Regex("""^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$""")

internal class PreviewBlockCache {
    var source: String? = null
    var blocks: List<MarkdownBlock> = emptyList()
}

@Immutable
private data class InlineStyleConfig(
    val linkColor: Color,
    val codeBg: Color,
    val codeInk: Color,
    val tagColor: Color,
    val resolveWikilinkColor: ((String) -> Color)?,
    val resolveTagColor: ((String) -> Color)?,
    val onWikilinkClick: (String) -> Unit,
    val onExternalLinkClick: (String) -> Unit,
)

private data class ParsedInlineLink(
    val label: String,
    val rawUrl: String,
    val nextIndex: Int,
)

private fun previewIndentDp(indentLevel: Int): Dp =
    (indentLevel.coerceIn(0, PREVIEW_MAX_INDENT_LEVEL) * PreviewIndentStep.value).dp

@Composable
internal fun MarkdownPreviewContent(
    blocks: List<MarkdownBlock>,
    onToggleChecklist: (Int) -> Unit,
    onWikilinkClick: (String) -> Unit,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    modifier: Modifier = Modifier,
) {
    if (blocks.isEmpty()) {
        Text(
            text = stringResource(R.string.notes_editor_preview_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = modifier.padding(top = PharosSpacing.xs),
        )
        return
    }

    val linkColor = PharosTheme.colors.accentInk
    val codeBg = PharosTheme.colors.surfaceSubtle
    val codeInk = MaterialTheme.colorScheme.onSurface
    val tagColor = PharosTheme.colors.accentInk
    val uriHandler = LocalUriHandler.current
    val currentOnWikilinkClick by rememberUpdatedState(onWikilinkClick)
    val currentOnToggleChecklist by rememberUpdatedState(onToggleChecklist)
    val stableWikilinkClick = remember { { targetTitle: String -> currentOnWikilinkClick(targetTitle) } }
    val stableExternalLinkClick = remember(uriHandler) {
        { safeUrl: String -> runCatching { uriHandler.openUri(safeUrl) }; Unit }
    }
    val inlineStyle = remember(
        linkColor, codeBg, codeInk, tagColor,
        resolveWikilinkColor, resolveTagColor, stableWikilinkClick, stableExternalLinkClick,
    ) {
        InlineStyleConfig(
            linkColor = linkColor, codeBg = codeBg, codeInk = codeInk, tagColor = tagColor,
            resolveWikilinkColor = resolveWikilinkColor, resolveTagColor = resolveTagColor,
            onWikilinkClick = stableWikilinkClick, onExternalLinkClick = stableExternalLinkClick,
        )
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        blocks.forEach { block ->
            key(block.blockKey()) {
                when (block) {
                    is MarkdownBlock.Heading -> HeadingBlockView(block, inlineStyle)
                    is MarkdownBlock.Paragraph -> Text(
                        text = rememberInlineAnnotatedString(block.text, inlineStyle),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = PreviewBodyLineHeight),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    is MarkdownBlock.ChecklistItem -> ChecklistBlockView(
                        block = block,
                        inlineStyle = inlineStyle,
                        onToggle = { currentOnToggleChecklist(block.lineIndex) },
                    )
                    is MarkdownBlock.BulletItem -> BulletBlockView(block, inlineStyle)
                    is MarkdownBlock.NumberedItem -> NumberedBlockView(block, inlineStyle)
                    is MarkdownBlock.Quote -> QuoteBlockView(block.text, inlineStyle)
                    is MarkdownBlock.Callout -> CalloutBlockView(block, inlineStyle)
                    is MarkdownBlock.CodeBlock -> CodeBlockView(block)
                    is MarkdownBlock.Table -> TableBlockView(block, inlineStyle)
                    is MarkdownBlock.Divider -> HorizontalDivider(
                        modifier = Modifier.padding(vertical = PharosSpacing.xs),
                        thickness = PreviewHairlineWidth,
                        color = PharosTheme.colors.hairline,
                    )
                }
            }
        }
    }
}

private fun MarkdownBlock.blockKey(): Int = when (this) {
    is MarkdownBlock.Heading -> lineIndex
    is MarkdownBlock.Paragraph -> lineIndex
    is MarkdownBlock.ChecklistItem -> lineIndex
    is MarkdownBlock.BulletItem -> lineIndex
    is MarkdownBlock.NumberedItem -> lineIndex
    is MarkdownBlock.Quote -> lineIndex
    is MarkdownBlock.Callout -> lineIndex
    is MarkdownBlock.CodeBlock -> lineIndex
    is MarkdownBlock.Table -> lineIndex
    is MarkdownBlock.Divider -> lineIndex
}

@Composable
private fun HeadingBlockView(block: MarkdownBlock.Heading, inlineStyle: InlineStyleConfig) {
    val style = when (block.level) {
        1 -> MaterialTheme.typography.headlineMedium
        2 -> MaterialTheme.typography.titleLarge
        else -> MaterialTheme.typography.titleMedium
    }
    val topSpace = when (block.level) {
        1 -> PharosSpacing.sm
        2 -> PharosSpacing.xs
        else -> 2.dp
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = topSpace).semantics { heading() }) {
        Text(
            text = rememberInlineAnnotatedString(block.text, inlineStyle),
            style = style,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (block.level == 1) {
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(thickness = PreviewHairlineWidth, color = PharosTheme.colors.hairline)
        }
    }
}

@Composable
private fun ChecklistBlockView(
    block: MarkdownBlock.ChecklistItem,
    inlineStyle: InlineStyleConfig,
    onToggle: () -> Unit,
) {
    val textColor = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
    val textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None
    val stateLabel = stringResource(
        if (block.checked) R.string.notes_editor_checklist_checked else R.string.notes_editor_checklist_unchecked
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = previewIndentDp(block.indentLevel))
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(vertical = 10.dp, horizontal = 2.dp)
            .semantics { stateDescription = stateLabel },
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (block.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = if (block.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = rememberInlineAnnotatedString(block.text, inlineStyle),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = PreviewBodyLineHeight, textDecoration = textDecoration),
            color = textColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BulletBlockView(block: MarkdownBlock.BulletItem, inlineStyle: InlineStyleConfig) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = previewIndentDp(block.indentLevel) + 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 10.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = rememberInlineAnnotatedString(block.text, inlineStyle),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = PreviewBodyLineHeight),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun NumberedBlockView(block: MarkdownBlock.NumberedItem, inlineStyle: InlineStyleConfig) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = previewIndentDp(block.indentLevel)),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = "${block.number}.",
            style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium, lineHeight = PreviewBodyLineHeight),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 24.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = rememberInlineAnnotatedString(block.text, inlineStyle),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = PreviewBodyLineHeight),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun QuoteBlockView(text: String, inlineStyle: InlineStyleConfig) {
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .width(PreviewCalloutRailWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outline),
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = rememberInlineAnnotatedString(text, inlineStyle),
            style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic, lineHeight = PreviewBodyLineHeight),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CalloutBlockView(block: MarkdownBlock.Callout, inlineStyle: InlineStyleConfig) {
    val isDark = PharosTheme.colors.isDark
    val accent = when (block.kind) {
        CalloutKind.NOTE -> PharosAppAccent.COBALT
        CalloutKind.TIP -> PharosAppAccent.EMERALD
        CalloutKind.WARN -> PharosAppAccent.AMBER
    }
    val containerColor = if (isDark) accent.darkContainer.copy(alpha = 0.72f) else accent.lightContainer
    val railColor = if (isDark) accent.darkPrimary else accent.primary
    val titleColor = if (isDark) accent.onDarkContainer else accent.onLightContainer
    val icon = when (block.kind) {
        CalloutKind.NOTE -> Icons.Rounded.Info
        CalloutKind.TIP -> Icons.Rounded.Lightbulb
        CalloutKind.WARN -> Icons.Rounded.WarningAmber
    }
    val defaultTitle = stringResource(
        when (block.kind) {
            CalloutKind.NOTE -> R.string.notes_editor_callout_note
            CalloutKind.TIP -> R.string.notes_editor_callout_tip
            CalloutKind.WARN -> R.string.notes_editor_callout_warn
        }
    )
    val displayTitle = block.title.takeIf { it.isNotBlank() } ?: defaultTitle

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(modifier = Modifier.width(PreviewCalloutRailWidth + 1.dp).fillMaxHeight().background(railColor))
            Column(
                modifier = Modifier.weight(1f).padding(PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = railColor, modifier = Modifier.size(16.dp))
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = titleColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (block.body.isNotBlank()) {
                    Text(
                        text = rememberInlineAnnotatedString(block.body, inlineStyle),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockView(block: MarkdownBlock.CodeBlock) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val label = block.language.ifBlank { stringResource(R.string.notes_editor_code_fallback_label) }
    val copyLabel = stringResource(team.pharos.design.R.string.pharos_guide_copy_action)
    val copiedLabel = stringResource(R.string.notes_snackbar_copied)
    var copied by remember(block.code) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_RESET_DELAY_MS)
            copied = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(PreviewHairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = PharosSpacing.sm, end = PharosSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(vertical = PharosSpacing.xs),
                )
                TextButton(
                    onClick = {
                        haptics.confirm()
                        copyCodeToClipboard(context, label, block.code)
                        copied = true
                    },
                    contentPadding = PaddingValues(horizontal = PharosSpacing.xs, vertical = 0.dp),
                    modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget),
                ) {
                    val actionTint = if (copied) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = actionTint,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (copied) copiedLabel else copyLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = actionTint,
                    )
                }
            }
            HorizontalDivider(thickness = PreviewHairlineWidth, color = PharosTheme.colors.hairline)
            Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(PharosSpacing.sm)) {
                Text(text = block.code, style = PharosTextStyles.monoCode, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

private fun copyCodeToClipboard(context: Context, label: String, code: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, code))
}

@Composable
private fun TableBlockView(block: MarkdownBlock.Table, inlineStyle: InlineStyleConfig) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(PreviewHairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            TableRowView(
                cells = block.headers,
                columnCount = block.headers.size,
                alignments = block.alignments,
                inlineStyle = inlineStyle,
                textStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                backgroundColor = PharosTheme.colors.surfaceSubtle,
                verticalAlignment = Alignment.CenterVertically,
            )
            block.rows.forEach { row ->
                HorizontalDivider(thickness = PreviewHairlineWidth, color = PharosTheme.colors.hairline)
                TableRowView(
                    cells = row,
                    columnCount = block.headers.size,
                    alignments = block.alignments,
                    inlineStyle = inlineStyle,
                    textStyle = MaterialTheme.typography.bodyMedium,
                    backgroundColor = Color.Transparent,
                    verticalAlignment = Alignment.Top,
                )
            }
        }
    }
}

@Composable
private fun TableRowView(
    cells: List<String>,
    columnCount: Int,
    alignments: List<TableAlignment>,
    inlineStyle: InlineStyleConfig,
    textStyle: TextStyle,
    backgroundColor: Color,
    verticalAlignment: Alignment.Vertical,
) {
    Row(modifier = Modifier.height(IntrinsicSize.Min).background(backgroundColor), verticalAlignment = verticalAlignment) {
        for (colIndex in 0 until columnCount) {
            val cell = cells.getOrNull(colIndex).orEmpty()
            val textAlign = when (alignments.getOrNull(colIndex)) {
                TableAlignment.CENTER -> TextAlign.Center
                TableAlignment.RIGHT -> TextAlign.End
                else -> TextAlign.Start
            }
            Text(
                text = rememberInlineAnnotatedString(cell, inlineStyle),
                style = textStyle,
                textAlign = textAlign,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .widthIn(min = PreviewTableCellMinWidth, max = PreviewTableCellMaxWidth)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            )
            if (colIndex < columnCount - 1) {
                Box(modifier = Modifier.width(PreviewHairlineWidth).fillMaxHeight().background(PharosTheme.colors.hairline))
            }
        }
    }
}

@Composable
private fun rememberInlineAnnotatedString(raw: String, inlineStyle: InlineStyleConfig): AnnotatedString =
    remember(raw, inlineStyle) { buildInlineMarkdownAnnotatedString(raw = raw, inlineStyle = inlineStyle) }

private fun buildInlineMarkdownAnnotatedString(raw: String, inlineStyle: InlineStyleConfig): AnnotatedString =
    buildAnnotatedString {
        var i = 0
        val len = raw.length

        while (i < len) {
            val ch = raw[i]

            if (ch == '\\' && i + 1 < len) {
                append(raw[i + 1])
                i += 2
                continue
            }

            if (ch == '[' && i + 1 < len && raw[i + 1] == '[') {
                val closeIdx = raw.indexOf("]]", startIndex = i + 2)
                if (closeIdx > i + 2) {
                    val inner = raw.substring(i + 2, closeIdx)
                    if (!inner.contains('\n') && !inner.contains('\r')) {
                        val pipeIdx = inner.indexOf('|')
                        val rawTarget = if (pipeIdx >= 0) inner.substring(0, pipeIdx) else inner
                        val rawAlias = if (pipeIdx >= 0) inner.substring(pipeIdx + 1).trim() else ""
                        val target = MarkdownBlockParser.sanitizeWikilinkTarget(rawTarget)
                        if (target != null) {
                            val label = rawAlias.ifEmpty { target }
                            val linkColor = inlineStyle.resolveWikilinkColor?.invoke(target) ?: inlineStyle.linkColor
                            appendClickableLink("wikilink:$target", label, linkColor) { inlineStyle.onWikilinkClick(target) }
                            i = closeIdx + 2
                            continue
                        }
                        val fallback = rawAlias.ifEmpty { rawTarget.trim() }
                        if (fallback.isNotEmpty()) {
                            append(fallback)
                            i = closeIdx + 2
                            continue
                        }
                    }
                }
            }

            if (ch == '[') {
                val parsed = parseInlineLink(raw, i)
                if (parsed != null) {
                    val safeUrl = MarkdownBlockParser.sanitizeLinkUrl(parsed.rawUrl)
                    if (safeUrl != null) {
                        appendClickableLink("url:$safeUrl", parsed.label, inlineStyle.linkColor) {
                            inlineStyle.onExternalLinkClick(safeUrl)
                        }
                    } else {
                        append(parsed.label)
                    }
                    i = parsed.nextIndex
                    continue
                }
            }

            if (ch == '`') {
                val closeIdx = raw.indexOf('`', startIndex = i + 1)
                if (closeIdx > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 0.9.em,
                            color = inlineStyle.codeInk,
                            background = inlineStyle.codeBg,
                        )
                    ) { append(raw.substring(i + 1, closeIdx)) }
                    i = closeIdx + 1
                    continue
                }
            }

            if (ch == '*' && i + 1 < len && raw[i + 1] == '*') {
                val closeIdx = raw.indexOf("**", startIndex = i + 2)
                if (closeIdx > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(raw.substring(i + 2, closeIdx)) }
                    i = closeIdx + 2
                    continue
                }
            }

            if (ch == '~' && i + 1 < len && raw[i + 1] == '~') {
                val closeIdx = raw.indexOf("~~", startIndex = i + 2)
                if (closeIdx > i + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(raw.substring(i + 2, closeIdx)) }
                    i = closeIdx + 2
                    continue
                }
            }

            if (ch == '*') {
                val closeIdx = raw.indexOf('*', startIndex = i + 1)
                if (closeIdx > i + 1 && raw[i + 1] != ' ') {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(raw.substring(i + 1, closeIdx)) }
                    i = closeIdx + 1
                    continue
                }
            }

            if (ch == '#' && (i == 0 || isInlineTagBoundary(raw[i - 1]))) {
                val tagEnd = scanInlineTagEnd(raw, i + 1)
                if (tagEnd > i + 1) {
                    val candidate = raw.substring(i + 1, tagEnd).trimEnd('/', '-')
                    if (candidate.isNotEmpty() && !InlineHexColorRegex.matches(candidate)) {
                        val effectiveTagColor = inlineStyle.resolveTagColor?.invoke(candidate) ?: inlineStyle.tagColor
                        withStyle(SpanStyle(color = effectiveTagColor, fontWeight = FontWeight.Medium)) {
                            append('#')
                            append(candidate)
                        }
                        i = i + 1 + candidate.length
                        continue
                    }
                }
            }

            append(ch)
            i += 1
        }
    }

private fun AnnotatedString.Builder.appendClickableLink(
    tag: String,
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    val link = LinkAnnotation.Clickable(
        tag = tag,
        styles = TextLinkStyles(
            style = SpanStyle(color = color, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline)
        ),
        linkInteractionListener = { onClick() },
    )
    withLink(link) { append(label) }
}

private fun parseInlineLink(raw: String, start: Int): ParsedInlineLink? {
    val labelEnd = findBalancedClose(raw, start + 1, MAX_INLINE_LINK_LABEL_CHARS, '[', ']') ?: return null
    if (labelEnd <= start + 1 || labelEnd + 1 >= raw.length || raw[labelEnd + 1] != '(') return null
    val urlStart = labelEnd + 2
    val urlEnd = findBalancedClose(raw, urlStart, MAX_INLINE_LINK_URL_CHARS, '(', ')') ?: return null
    return ParsedInlineLink(
        label = raw.substring(start + 1, labelEnd),
        rawUrl = raw.substring(urlStart, urlEnd),
        nextIndex = urlEnd + 1,
    )
}

private fun findBalancedClose(raw: String, start: Int, maxChars: Int, open: Char, close: Char): Int? {
    val limit = minOf(raw.length, start + maxChars)
    var idx = start
    var depth = 1
    while (idx < limit && depth > 0) {
        val ch = raw[idx]
        if (ch == '\\' && idx + 1 < limit) {
            idx += 2
            continue
        }
        if (ch == '\n' || ch == '\r') return null
        if (ch == open) depth += 1 else if (ch == close) depth -= 1
        idx += 1
    }
    return if (depth == 0) idx - 1 else null
}

private fun isInlineTagBoundary(ch: Char): Boolean =
    ch.isWhitespace() || ch == '(' || ch == '[' || ch == '{' || ch == ',' || ch == ';' || ch == ':'

private fun scanInlineTagEnd(text: String, start: Int): Int {
    if (start >= text.length || !text[start].isLetter()) return start
    var end = start + 1
    while (end < text.length) {
        val c = text[end]
        if (c.isLetterOrDigit() || c == '_' || c == '/' || c == '-') end += 1 else break
    }
    return end
}
