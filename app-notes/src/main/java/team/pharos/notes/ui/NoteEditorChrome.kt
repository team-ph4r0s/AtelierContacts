package team.pharos.notes.ui

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.ChecklistStats
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.normalizeLinkTag

internal const val NOTE_TINT_LIGHT_ALPHA = 0.14f
internal const val NOTE_TINT_DARK_ALPHA = 0.22f

private val HairlineWidth = 0.5.dp
private val TopBarHeight = 60.dp
private val ToolbarHeight = 48.dp
private val FooterHeight = 36.dp
private val BodyEditorialLineHeight = 25.sp
private const val DisabledActionAlpha = 0.38f

internal data class NoteTintOption(val colorArgb: Int, val labelRes: Int)

internal val NoteTintOptions: List<NoteTintOption> = listOf(
    NoteTintOption(0, R.string.notes_editor_color_default),
    NoteTintOption(0xFF9C580C.toInt(), R.string.notes_editor_color_amber),
    NoteTintOption(0xFF1D5BD6.toInt(), R.string.notes_editor_color_cobalt),
    NoteTintOption(0xFF0B7550.toInt(), R.string.notes_editor_color_emerald),
    NoteTintOption(0xFF0B7A8C.toInt(), R.string.notes_editor_color_teal),
    NoteTintOption(0xFF6B3FA0.toInt(), R.string.notes_editor_color_plum),
    NoteTintOption(0xFF475569.toInt(), R.string.notes_editor_color_slate),
)

@Composable
internal fun EditorTopBar(
    isPreviewMode: Boolean,
    isPinned: Boolean,
    isLocked: Boolean,
    isArchived: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    showOverflowMenu: Boolean,
    onBack: () -> Unit,
    onToggleMode: (Boolean) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onTogglePin: () -> Unit,
    onLockClick: () -> Unit,
    onOverflowExpandedChange: (Boolean) -> Unit,
    onHistoryClick: () -> Unit,
    onBacklinksClick: () -> Unit,
    onExportClick: (NoteExportFormat) -> Unit,
    onCreateCalendarEventClick: () -> Unit,
    onSendViaMessagesClick: () -> Unit,
    onOpenOrCreateContactClick: () -> Unit,
    onOpenFilesClick: () -> Unit,
    onArchiveClick: () -> Unit,
    onTrashClick: () -> Unit,
    onNotebookClick: (() -> Unit)? = null,
    onColorClick: (() -> Unit)? = null,
    onAddTagClick: (() -> Unit)? = null,
    onHelpClick: (() -> Unit)? = null,
    hasActiveReminder: Boolean = false,
    onReminderClick: (() -> Unit)? = null,
    onAppearanceClick: (() -> Unit)? = null, onOcrClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val isRu = rememberIsRussianLocale()
    val compactMod = Modifier.size(width = 44.dp, height = PharosSpacing.minTouchTarget)
    val touchMod = Modifier.size(PharosSpacing.minTouchTarget)
    val enabledTint = MaterialTheme.colorScheme.onSurfaceVariant
    val disabledTint = enabledTint.copy(alpha = DisabledActionAlpha)
    val closeMenu = { onOverflowExpandedChange(false) }

    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = TopBarHeight).padding(horizontal = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TopBarIconAction(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.notes_editor_back), MaterialTheme.colorScheme.onSurface, compactMod, onClick = onBack)
        EditorModeTogglePill(isPreviewMode = isPreviewMode, onToggleMode = onToggleMode)
        Spacer(modifier = Modifier.weight(1f))

        if (!isPreviewMode) {
            TopBarIconAction(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.notes_editor_undo), if (canUndo) MaterialTheme.colorScheme.onSurface else disabledTint, compactMod, enabled = canUndo, onClick = onUndo)
            TopBarIconAction(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.notes_editor_redo), if (canRedo) MaterialTheme.colorScheme.onSurface else disabledTint, compactMod, enabled = canRedo, onClick = onRedo)
        }
        TopBarIconAction(
            icon = if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
            contentDesc = stringResource(if (isPinned) R.string.notes_editor_unpin else R.string.notes_editor_pin),
            tint = if (isPinned) MaterialTheme.colorScheme.primary else enabledTint,
            modifier = compactMod,
            onClick = onTogglePin,
        )
        TopBarIconAction(
            icon = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
            contentDesc = stringResource(if (isLocked) R.string.notes_editor_unlock else R.string.notes_editor_lock),
            tint = if (isLocked) MaterialTheme.colorScheme.primary else enabledTint,
            modifier = touchMod,
            onClick = onLockClick,
        )
        Box {
            TopBarIconAction(Icons.Rounded.MoreVert, stringResource(R.string.notes_editor_more), enabledTint, touchMod, onClick = { onOverflowExpandedChange(true) })
            DropdownMenu(expanded = showOverflowMenu, onDismissRequest = closeMenu) {
                OverflowMenuRow(stringResource(R.string.notes_editor_history), Icons.Rounded.History) { closeMenu(); onHistoryClick() }
                if (!isLocked) {
                    OverflowMenuRow(stringResource(R.string.notes_editor_backlinks_graph), Icons.Rounded.Hub) { closeMenu(); onBacklinksClick() }
                }
                val hasMeta = onNotebookClick != null || onColorClick != null || onAppearanceClick != null || onOcrClick != null || onReminderClick != null || (!isLocked && onAddTagClick != null) || onHelpClick != null
                if (hasMeta) {
                    MenuHairline()
                    onNotebookClick?.let { cb -> OverflowMenuRow(stringResource(R.string.notes_editor_notebook_picker_title), Icons.AutoMirrored.Rounded.MenuBook) { closeMenu(); cb() } }
                    onColorClick?.let { cb -> OverflowMenuRow(stringResource(R.string.notes_editor_color_label), Icons.Rounded.Brush) { closeMenu(); cb() } }
                    onAppearanceClick?.let { cb -> OverflowMenuRow(stringResource(R.string.notes_editor_appearance), Icons.Rounded.Palette) { closeMenu(); cb() } }
                    onOcrClick?.let { cb -> OverflowMenuRow(stringResource(R.string.notes_ocr_action), Icons.Rounded.DocumentScanner) { closeMenu(); cb() } }
                    onReminderClick?.let { cb ->
                        OverflowMenuRow(
                            label = stringResource(R.string.notes_editor_reminder),
                            icon = if (hasActiveReminder) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        ) { closeMenu(); cb() }
                    }
                    if (!isLocked) {
                        onAddTagClick?.let { cb -> OverflowMenuRow(stringResource(R.string.notes_editor_add_tag), Icons.Rounded.Tag) { closeMenu(); cb() } }
                    }
                    onHelpClick?.let { cb -> OverflowMenuRow(localizedHelpLabel(isRu), Icons.AutoMirrored.Rounded.HelpOutline) { closeMenu(); cb() } }
                }
                MenuHairline()
                OverflowMenuRow(stringResource(R.string.notes_editor_export_md), Icons.Rounded.Description) { closeMenu(); onExportClick(NoteExportFormat.MARKDOWN) }
                OverflowMenuRow(stringResource(R.string.notes_editor_export_txt), Icons.AutoMirrored.Rounded.TextSnippet) { closeMenu(); onExportClick(NoteExportFormat.PLAIN_TEXT) }
                OverflowMenuRow(stringResource(R.string.notes_editor_export_html), Icons.Rounded.Code) { closeMenu(); onExportClick(NoteExportFormat.HTML) }
                OverflowMenuRow(stringResource(R.string.notes_editor_export_pdf), Icons.Rounded.PictureAsPdf) { closeMenu(); onExportClick(NoteExportFormat.PDF) }
                MenuHairline()
                if (!isLocked) {
                    OverflowMenuRow(stringResource(R.string.notes_editor_create_calendar_event), Icons.Rounded.Event) { closeMenu(); onCreateCalendarEventClick() }
                    OverflowMenuRow(stringResource(R.string.notes_editor_send_message), Icons.Rounded.Sms) { closeMenu(); onSendViaMessagesClick() }
                    OverflowMenuRow(stringResource(R.string.notes_editor_open_contact), Icons.Rounded.PersonAdd) { closeMenu(); onOpenOrCreateContactClick() }
                }
                OverflowMenuRow(stringResource(R.string.notes_editor_open_files), Icons.Rounded.FolderOpen) { closeMenu(); onOpenFilesClick() }
                MenuHairline()
                OverflowMenuRow(
                    label = stringResource(if (isArchived) R.string.notes_editor_unarchive else R.string.notes_editor_archive),
                    icon = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                ) { closeMenu(); onArchiveClick() }
                OverflowMenuRow(stringResource(R.string.notes_editor_trash), Icons.Rounded.DeleteOutline, isDanger = true) { closeMenu(); onTrashClick() }
            }
        }
    }
}

@Composable
private fun TopBarIconAction(
    icon: ImageVector,
    contentDesc: String,
    tint: Color,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Icon(imageVector = icon, contentDescription = contentDesc, tint = tint)
    }
}

@Composable
private fun MenuHairline() = HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)

@Composable
private fun OverflowMenuRow(label: String, icon: ImageVector, isDanger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = if (isDanger) PharosTheme.colors.danger else Color.Unspecified, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(icon, null, tint = if (isDanger) PharosTheme.colors.danger else MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick,
    )
}

@Composable
private fun EditorModeTogglePill(isPreviewMode: Boolean, onToggleMode: (Boolean) -> Unit) {
    val pillShape = RoundedCornerShape(PharosCornerRadius.pill)
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(vertical = 6.dp).clip(pillShape).background(PharosTheme.colors.surfaceSubtle).border(HairlineWidth, PharosTheme.colors.hairline, pillShape))
        Row(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ModePillSegment(!isPreviewMode, Icons.Rounded.Edit, stringResource(R.string.notes_editor_mode_edit)) { onToggleMode(false) }
            ModePillSegment(isPreviewMode, Icons.Rounded.Visibility, stringResource(R.string.notes_editor_mode_preview)) { onToggleMode(true) }
        }
    }
}

@Composable
private fun ModePillSegment(selected: Boolean, icon: ImageVector, contentDesc: String, onClick: () -> Unit) {
    val pillShape = RoundedCornerShape(PharosCornerRadius.pill)
    Box(
        modifier = Modifier.defaultMinSize(minWidth = 36.dp, minHeight = PharosSpacing.minTouchTarget).clip(pillShape).clickable(role = Role.Tab, onClick = onClick).semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(width = 34.dp, height = 30.dp).clip(pillShape).background(if (selected) PharosTheme.colors.accentSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun EditorTitleField(
    value: String,
    onValueChange: (String) -> Unit,
    readOnly: Boolean,
    isLocked: Boolean = false,
    fontFamily: FontFamily? = null,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.notes_editor_title_placeholder)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val baseStyle = MaterialTheme.typography.headlineSmall
    val style = remember(baseStyle, onSurface, fontFamily) {
        baseStyle.copy(color = onSurface, fontFamily = fontFamily ?: baseStyle.fontFamily, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp)
    }
    val primary = MaterialTheme.colorScheme.primary
    val cursorBrush = remember(primary) { SolidColor(primary) }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = readOnly,
        textStyle = style,
        keyboardOptions = rememberEditorKeyboardOptions(isLocked, sentences = true),
        cursorBrush = cursorBrush,
        singleLine = false,
        maxLines = 4,
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner -> EditorPlaceholderBox(value.isEmpty(), placeholder, style, inner) },
    )
}

@Composable
internal fun EditorMetadataStrip(
    notebookName: String,
    notebookColorArgb: Int,
    colorArgb: Int,
    tags: List<String>,
    tagColors: Map<String, Int> = emptyMap(),
    isLocked: Boolean = false,
    onNotebookClick: () -> Unit,
    onColorClick: () -> Unit,
    onAddTagClick: () -> Unit,
    onRemoveTag: (String) -> Unit,
    reminderAtMillis: Long? = null,
    onReminderClick: (() -> Unit)? = null,
    badgeKey: String = "", onAppearanceClick: (() -> Unit)? = null, onOcrClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val chipShape = RoundedCornerShape(PharosCornerRadius.chip)
    val hairlineBorder = BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    val colorDesc = stringResource(R.string.notes_editor_color_label)

    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = PharosSpacing.screenHorizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MetadataChipTrigger(onClick = onNotebookClick) {
            Surface(shape = chipShape, color = PharosTheme.colors.surfaceSubtle, border = hairlineBorder) {
                Row(
                    modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (notebookColorArgb != 0) Color(notebookColorArgb) else MaterialTheme.colorScheme.primary))
                    Text(notebookName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
                    Icon(Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                }
            }
        }

        Box(
            modifier = Modifier.size(PharosSpacing.minTouchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onColorClick).semantics { contentDescription = colorDesc },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = chipShape, color = PharosTheme.colors.surfaceSubtle, border = hairlineBorder, modifier = Modifier.size(width = 38.dp, height = 32.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    val dotMod = Modifier.size(14.dp).clip(CircleShape)
                    if (colorArgb != 0) {
                        Box(dotMod.background(Color(colorArgb)))
                    } else {
                        Box(dotMod.border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), CircleShape))
                    }
                }
            }
        }

        EditorAppearanceStripItems(badgeKey = badgeKey, onAppearanceClick = onAppearanceClick, onOcrClick = onOcrClick)

        if (onReminderClick != null) {
            val context = LocalContext.current
            val cfg = LocalConfiguration.current
            val locale = remember(cfg) { cfg.locales.get(0) ?: Locale.getDefault() }
            val activeReminder = reminderAtMillis?.takeIf { it > System.currentTimeMillis() }
            val formatted = remember(context, activeReminder, locale) { activeReminder?.let { formatReminderCompactLabel(context, it, locale) }.orEmpty() }
            val desc = if (formatted.isNotEmpty()) stringResource(R.string.notes_editor_reminder_active_cd, formatted) else stringResource(R.string.notes_editor_reminder_cd)
            val tint = if (activeReminder != null) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
            MetadataChipTrigger(onClick = onReminderClick, contentDesc = desc) {
                Surface(shape = chipShape, color = if (activeReminder != null) PharosTheme.colors.accentSoft else Color.Transparent, border = if (activeReminder != null) null else hairlineBorder) {
                    Row(modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(if (activeReminder != null) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone, null, tint = tint, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (formatted.isNotEmpty()) formatted else stringResource(R.string.notes_editor_reminder),
                            style = if (formatted.isNotEmpty()) PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium) else MaterialTheme.typography.labelMedium,
                            color = tint, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }

        if (isLocked) {
            Surface(shape = chipShape, color = PharosTheme.colors.accentSoft.copy(alpha = 0.72f)) {
                Row(
                    modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Lock, null, tint = PharosTheme.colors.accentInk, modifier = Modifier.size(14.dp))
                    Text(stringResource(R.string.notes_list_encrypted_label), style = MaterialTheme.typography.labelMedium, color = PharosTheme.colors.accentInk, maxLines = 1, softWrap = false)
                }
            }
        } else {
            tags.forEach { tag ->
                key(tag) {
                    MetadataTagChip(tag = tag, resolvedArgb = tagColors[normalizeLinkTag(tag)] ?: 0, onRemove = { onRemoveTag(tag) })
                }
            }
            MetadataChipTrigger(onClick = onAddTagClick) {
                Surface(shape = chipShape, color = Color.Transparent, border = hairlineBorder) {
                    Row(
                        modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        Text(stringResource(R.string.notes_editor_add_tag), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetadataChipTrigger(onClick: () -> Unit, contentDesc: String? = null, content: @Composable () -> Unit) {
    val base = Modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget).clip(RoundedCornerShape(PharosCornerRadius.chip)).clickable(role = Role.Button, onClick = onClick)
    Box(
        modifier = if (contentDesc != null) base.semantics { contentDescription = contentDesc } else base,
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun MetadataTagChip(tag: String, resolvedArgb: Int, onRemove: () -> Unit) {
    val removeDesc = stringResource(R.string.notes_editor_remove_tag, tag)
    val tagTint = if (resolvedArgb != 0) Color(resolvedArgb) else PharosTheme.colors.accentInk
    val tagBg = if (resolvedArgb != 0) tagTint.copy(alpha = 0.14f) else PharosTheme.colors.accentSoft.copy(alpha = 0.72f)

    Surface(shape = RoundedCornerShape(PharosCornerRadius.chip), color = tagBg) {
        Row(
            modifier = Modifier.heightIn(min = 32.dp).padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (resolvedArgb != 0) Box(Modifier.size(7.dp).clip(CircleShape).background(tagTint))
            Text("#$tag", style = MaterialTheme.typography.labelMedium, color = tagTint, maxLines = 1, softWrap = false)
            Box(
                modifier = Modifier.defaultMinSize(minWidth = 44.dp, minHeight = PharosSpacing.minTouchTarget).clip(CircleShape).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = removeDesc },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, null, tint = tagTint.copy(alpha = 0.8f), modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
internal fun EditorBodyField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    isLocked: Boolean = false,
    fontFamily: FontFamily? = null,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.notes_editor_body_placeholder)
    val onSurface = MaterialTheme.colorScheme.onSurface
    val baseStyle = MaterialTheme.typography.bodyLarge
    val style = remember(baseStyle, onSurface, fontFamily) { baseStyle.copy(color = onSurface, fontFamily = fontFamily ?: baseStyle.fontFamily, lineHeight = BodyEditorialLineHeight) }
    val primary = MaterialTheme.colorScheme.primary
    val cursorBrush = remember(primary) { SolidColor(primary) }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style,
        keyboardOptions = rememberEditorKeyboardOptions(isLocked, sentences = false),
        cursorBrush = cursorBrush,
        modifier = modifier,
        decorationBox = { inner -> EditorPlaceholderBox(value.text.isEmpty(), placeholder, style, inner) },
    )
}

@Composable
private fun EditorPlaceholderBox(isEmpty: Boolean, placeholder: String, style: TextStyle, innerTextField: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth()) {
        if (isEmpty) Text(placeholder, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
        innerTextField()
    }
}

@Composable
internal fun EditorAttachmentStrip(
    attachments: List<NoteAttachment>,
    onAttachmentClick: (NoteAttachment) -> Unit,
    onRequestDelete: (NoteAttachment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val stripLabel = stringResource(R.string.notes_editor_attachments_label)
    val deleteDesc = stringResource(R.string.notes_editor_attachment_delete)
    val cardShape = RoundedCornerShape(PharosCornerRadius.control)

    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).semantics { contentDescription = stripLabel },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
    ) {
        attachments.forEach { attachment ->
            key(attachment.id, attachment.relativePath) {
                val fileName = remember(attachment.relativePath) { attachment.relativePath.substringAfterLast('/') }
                val sizeLabel = remember(context, attachment.sizeBytes) { Formatter.formatShortFileSize(context, attachment.sizeBytes) }
                val leadingIcon = when (attachment.kind) {
                    AttachmentKind.IMAGE -> Icons.Rounded.Image
                    AttachmentKind.SKETCH -> Icons.Rounded.Brush
                    AttachmentKind.VOICE -> Icons.Rounded.PlayArrow
                }
                Surface(
                    shape = cardShape,
                    color = PharosTheme.colors.surfaceSubtle,
                    border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                    modifier = Modifier.clip(cardShape).clickable(role = Role.Button) { onAttachmentClick(attachment) },
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget).padding(start = PharosSpacing.xs, end = 2.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(leadingIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Column(modifier = Modifier.widthIn(max = 180.dp)) {
                            Text(fileName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(sizeLabel, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                        }
                        Box(
                            modifier = Modifier.size(PharosSpacing.minTouchTarget).clip(CircleShape).clickable(role = Role.Button) { onRequestDelete(attachment) }.semantics { contentDescription = deleteDesc },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EasyNotesFormattingBar(
    onChecklist: () -> Unit,
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onBulletList: () -> Unit,
    onPhoto: () -> Unit,
    onVoice: () -> Unit,
    onOpenMoreFormatting: () -> Unit,
    containerColor: Color,
    voiceEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val moreDesc = localizedFormattingLabel(rememberIsRussianLocale())
    val chipShape = RoundedCornerShape(PharosCornerRadius.chip)

    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = ToolbarHeight).background(containerColor).padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        val slotMod = Modifier.weight(1f)
        FormattingBarIconAction(Icons.Rounded.CheckBox, stringResource(R.string.notes_editor_fmt_checklist), onChecklist, modifier = slotMod)
        FormattingBarIconAction(Icons.Rounded.FormatBold, stringResource(R.string.notes_editor_fmt_bold), onBold, modifier = slotMod)
        FormattingBarIconAction(Icons.Rounded.FormatItalic, stringResource(R.string.notes_editor_fmt_italic), onItalic, modifier = slotMod)
        FormattingBarIconAction(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.notes_editor_fmt_bullet), onBulletList, modifier = slotMod)
        FormattingBarIconAction(Icons.Rounded.Image, stringResource(R.string.notes_editor_fmt_photo), onPhoto, modifier = slotMod)
        FormattingBarIconAction(Icons.Rounded.Mic, stringResource(R.string.notes_editor_fmt_voice), onVoice, enabled = voiceEnabled, modifier = slotMod)
        Box(
            modifier = slotMod.defaultMinSize(minWidth = 44.dp, minHeight = PharosSpacing.minTouchTarget).clip(chipShape).clickable(role = Role.Button, onClick = onOpenMoreFormatting).semantics { contentDescription = moreDesc },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.clip(chipShape).background(PharosTheme.colors.accentSoft).padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Aa", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = PharosTheme.colors.accentInk, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun FormattingBarIconAction(icon: ImageVector, contentDesc: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.defaultMinSize(minWidth = 44.dp, minHeight = PharosSpacing.minTouchTarget).clip(RoundedCornerShape(PharosCornerRadius.chip)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DisabledActionAlpha), modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun MoreFormattingSheetContent(
    onHeading1: () -> Unit,
    onHeading2: () -> Unit,
    onHeading3: () -> Unit,
    onStrike: () -> Unit,
    onInlineCode: () -> Unit,
    onCodeBlock: () -> Unit,
    onQuote: () -> Unit,
    onCallout: () -> Unit,
    onDivider: () -> Unit,
    onNumberedList: () -> Unit,
    onLink: () -> Unit,
    onTable: () -> Unit,
    onSketch: () -> Unit,
    onHelp: () -> Unit,
    showTitle: Boolean = true,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val isRu = rememberIsRussianLocale()
    fun dispatch(action: () -> Unit) {
        onDismiss()
        action()
    }

    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        if (showTitle) Text(localizedFormattingLabel(isRu), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            FormattingHeadingButton("H1", stringResource(R.string.notes_editor_fmt_h1), FontWeight.Bold, { dispatch(onHeading1) }, Modifier.weight(1f))
            FormattingHeadingButton("H2", stringResource(R.string.notes_editor_fmt_h2), FontWeight.SemiBold, { dispatch(onHeading2) }, Modifier.weight(1f))
            FormattingHeadingButton("H3", stringResource(R.string.notes_editor_fmt_h3), FontWeight.Medium, { dispatch(onHeading3) }, Modifier.weight(1f))
        }
        MenuHairline()
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_strike), Icons.Rounded.FormatStrikethrough) { dispatch(onStrike) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_code), Icons.Rounded.Code) { dispatch(onInlineCode) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_code_block), Icons.Rounded.Terminal) { dispatch(onCodeBlock) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_numbered), Icons.Rounded.FormatListNumbered) { dispatch(onNumberedList) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_quote), Icons.Rounded.FormatQuote) { dispatch(onQuote) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_callout), Icons.Rounded.Info) { dispatch(onCallout) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_divider), Icons.Rounded.HorizontalRule) { dispatch(onDivider) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_link), Icons.Rounded.Link) { dispatch(onLink) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_table), Icons.Rounded.TableChart) { dispatch(onTable) }
            FormattingSheetChip(stringResource(R.string.notes_editor_fmt_sketch), Icons.Rounded.Brush) { dispatch(onSketch) }
            FormattingSheetChip(localizedHelpLabel(isRu), Icons.AutoMirrored.Rounded.HelpOutline) { dispatch(onHelp) }
        }
    }
}

@Composable
private fun FormattingHeadingButton(label: String, contentDesc: String, fontWeight: FontWeight, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(PharosCornerRadius.control)
    Surface(
        shape = shape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        modifier = modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget).clip(shape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = contentDesc },
    ) {
        Box(Modifier.heightIn(min = PharosSpacing.minTouchTarget), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = fontWeight), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun FormattingSheetChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(PharosCornerRadius.control)
    Surface(
        shape = shape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget).clip(shape).clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget).padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun EditorStatusFooter(
    wordCount: Int,
    readingMinutes: Int,
    checklistStats: ChecklistStats,
    isSaving: Boolean,
    isDirty: Boolean,
    hasSavedNote: Boolean,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    val isRu = rememberIsRussianLocale()
    val statusText = when {
        isSaving || isDirty -> localizedSavingLabel(isRu)
        hasSavedNote -> stringResource(R.string.notes_editor_saved_status)
        else -> null
    }
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = FooterHeight).background(containerColor).padding(horizontal = PharosSpacing.screenHorizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        FlowRow(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            modifier = Modifier.weight(1f),
        ) {
            FooterMetric(stringResource(R.string.notes_editor_footer_words, wordCount))
            if (wordCount > 0 && readingMinutes > 0) FooterMetric(stringResource(R.string.notes_editor_footer_read_min, readingMinutes))
            if (checklistStats.total > 0) {
                FooterMetric(
                    text = stringResource(R.string.notes_editor_footer_checklist, checklistStats.checked, checklistStats.total),
                    color = if (checklistStats.isComplete) PharosTheme.colors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (statusText != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(statusText, style = MaterialTheme.typography.labelSmall, color = if (isSaving || isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FooterMetric(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = PharosTextStyles.tabularNumberCaption, color = color, maxLines = 1, softWrap = false)

@Composable
private fun rememberEditorKeyboardOptions(isLocked: Boolean, sentences: Boolean): KeyboardOptions =
    remember(isLocked, sentences) {
        when {
            isLocked -> KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
            )
            sentences -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            else -> KeyboardOptions.Default
        }
    }

@Composable
private fun rememberIsRussianLocale(): Boolean {
    val cfg = LocalConfiguration.current
    return remember(cfg) { (cfg.locales.get(0) ?: Locale.getDefault()).language.equals("ru", ignoreCase = true) }
}

private fun localizedFormattingLabel(isRu: Boolean): String = if (isRu) "Форматирование" else "Formatting"
private fun localizedHelpLabel(isRu: Boolean): String = if (isRu) "Справка" else "Formatting guide"
private fun localizedSavingLabel(isRu: Boolean): String = if (isRu) "Сохранение…" else "Saving…"
