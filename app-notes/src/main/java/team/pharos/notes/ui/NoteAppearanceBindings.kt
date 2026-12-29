package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NotePaperStyle

internal const val MAX_SAVEABLE_TEXT_CHARS: Int = 120_000
private val AppearanceChipHairlineWidth = 0.5.dp

internal val NoteAppearanceColorPalette: List<Int> = NoteTintOptions.map { it.colorArgb }

internal data class SavedEditorSnapshot(
    val title: String,
    val body: String,
    val notebookId: Long,
    val tags: List<String>,
    val colorArgb: Int,
    val isPinned: Boolean,
)

internal fun buildBodyFieldSaver(
    currentIsLocked: State<Boolean>,
    currentInitialPlaintext: State<String>,
): Saver<TextFieldValue, List<Any>> = Saver(
    save = { v ->
        if (currentIsLocked.value) {
            null
        } else {
            val s = v.selection.start.coerceIn(0, v.text.length)
            val e = v.selection.end.coerceIn(0, v.text.length)
            when {
                v.text == currentInitialPlaintext.value -> listOf(true, s, e)
                v.text.length <= MAX_SAVEABLE_TEXT_CHARS -> listOf(false, v.text, s, e)
                else -> null
            }
        }
    },
    restore = { saved ->
        val matchesInitial = saved.getOrNull(0) as? Boolean ?: return@Saver null
        val text = if (matchesInitial) {
            currentInitialPlaintext.value
        } else {
            saved.getOrNull(1) as? String ?: return@Saver null
        }
        val idx = if (matchesInitial) 1 else 2
        val s = ((saved.getOrNull(idx) as? Int) ?: text.length).coerceIn(0, text.length)
        val e = ((saved.getOrNull(idx + 1) as? Int) ?: s).coerceIn(0, text.length)
        TextFieldValue(text, TextRange(s, e))
    },
)

internal fun buildSnapshotSaver(
    currentIsLocked: State<Boolean>,
    currentInitialPlaintext: State<String>,
): Saver<SavedEditorSnapshot, Any> = listSaver(
    save = { s ->
        if (currentIsLocked.value) {
            emptyList()
        } else {
            listOf(
                s.title,
                if (s.body == currentInitialPlaintext.value || s.body.length > MAX_SAVEABLE_TEXT_CHARS) {
                    null
                } else {
                    s.body
                },
                s.notebookId,
                ArrayList(s.tags),
                s.colorArgb,
                s.isPinned,
            )
        }
    },
    restore = { l ->
        if (l.size < 6) {
            null
        } else {
            @Suppress("UNCHECKED_CAST")
            SavedEditorSnapshot(
                title = l[0] as? String ?: "",
                body = (l[1] as? String) ?: currentInitialPlaintext.value,
                notebookId = l[2] as? Long ?: 0L,
                tags = (l[3] as? List<String>).orEmpty(),
                colorArgb = l[4] as? Int ?: 0,
                isPinned = l[5] as? Boolean ?: false,
            )
        }
    },
)

internal fun insertOcrTextIntoField(
    current: TextFieldValue,
    extractedText: String,
): TextFieldValue? {
    val cleaned = extractedText.trim()
    if (cleaned.isEmpty()) return null
    val cur = current.text
    val start = current.selection.min.coerceIn(0, cur.length)
    val end = current.selection.max.coerceIn(start, cur.length)
    val lead = when {
        start == 0 || cur[start - 1] == '\n' -> ""
        else -> "\n\n"
    }
    val trail = if (end < cur.length && cur[end] != '\n') "\n" else ""
    val inserted = "$lead$cleaned$trail"
    val updated = buildString(cur.length + inserted.length) {
        append(cur, 0, start)
        append(inserted)
        append(cur, end, cur.length)
    }
    val cursor = (start + lead.length + cleaned.length).coerceIn(0, updated.length)
    return TextFieldValue(updated, TextRange(cursor))
}

@Composable
internal fun rememberAppearanceIsRussian(): Boolean {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
}

@Composable
internal fun WithNoteFontStyle(
    fontStyle: NoteFontStyle,
    content: @Composable () -> Unit,
) {
    if (fontStyle == NoteFontStyle.DEFAULT) {
        content()
        return
    }
    val family = remember(fontStyle) { fontStyle.toFontFamily() }
    val base = MaterialTheme.typography
    val themed = remember(base, family) {
        base.copy(
            headlineLarge = base.headlineLarge.copy(fontFamily = family),
            headlineMedium = base.headlineMedium.copy(fontFamily = family),
            headlineSmall = base.headlineSmall.copy(fontFamily = family),
            titleLarge = base.titleLarge.copy(fontFamily = family),
            titleMedium = base.titleMedium.copy(fontFamily = family),
            titleSmall = base.titleSmall.copy(fontFamily = family),
            bodyLarge = base.bodyLarge.copy(fontFamily = family),
            bodyMedium = base.bodyMedium.copy(fontFamily = family),
            bodySmall = base.bodySmall.copy(fontFamily = family),
        )
    }
    MaterialTheme(typography = themed, content = content)
}

@Composable
internal fun EditorAppearanceStripItems(
    badgeKey: String,
    onAppearanceClick: (() -> Unit)?,
    onOcrClick: (() -> Unit)?,
) {
    val isRussian = rememberAppearanceIsRussian()
    val chipShape = RoundedCornerShape(PharosCornerRadius.chip)
    val hairlineBorder = BorderStroke(AppearanceChipHairlineWidth, PharosTheme.colors.hairline)

    if (badgeKey.isNotEmpty()) {
        val appearanceDesc = stringResource(R.string.notes_editor_appearance_cd)
        val badgeModifier = if (onAppearanceClick != null) {
            Modifier
                .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)
                .clip(chipShape)
                .clickable(role = Role.Button, onClick = onAppearanceClick)
                .semantics { contentDescription = appearanceDesc }
        } else {
            Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        }
        Box(modifier = badgeModifier, contentAlignment = Alignment.Center) {
            NoteBadgeChip(badgeKey = badgeKey, isRussian = isRussian)
        }
    }

    if (onAppearanceClick != null) {
        val appearanceDesc = stringResource(R.string.notes_editor_appearance_cd)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)
                .clip(chipShape)
                .clickable(role = Role.Button, onClick = onAppearanceClick)
                .semantics { contentDescription = appearanceDesc },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = chipShape, color = Color.Transparent, border = hairlineBorder) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.notes_editor_appearance),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }

    if (onOcrClick != null) {
        val ocrDesc = stringResource(R.string.notes_ocr_action_cd)
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)
                .clip(chipShape)
                .clickable(role = Role.Button, onClick = onOcrClick)
                .semantics { contentDescription = ocrDesc },
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = chipShape, color = Color.Transparent, border = hairlineBorder) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.notes_ocr_action),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteAppearanceAndOcrModalHost(
    showStyleSheet: Boolean,
    selectedColorArgb: Int,
    selectedPaperStyle: NotePaperStyle,
    selectedFontStyle: NoteFontStyle,
    selectedBadgeKey: String,
    onColorSelected: (Int) -> Unit,
    onPaperStyleSelected: (NotePaperStyle) -> Unit,
    onFontStyleSelected: (NoteFontStyle) -> Unit,
    onBadgeSelected: (String) -> Unit,
    onDismissStyleSheet: () -> Unit,
    showOcrSheet: Boolean,
    openAttachmentsOnlyInArca: Boolean,
    allowCreateNewNote: Boolean,
    onInsertOcrText: (String) -> Unit,
    onCreateNewNoteFromOcr: (String) -> Unit,
    onDismissOcrSheet: () -> Unit,
) {
    val isRussian = rememberAppearanceIsRussian()

    if (showStyleSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissStyleSheet,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            NoteStyleSheetContent(
                selectedColorArgb = selectedColorArgb,
                colorPalette = NoteAppearanceColorPalette,
                selectedPaperStyle = selectedPaperStyle,
                selectedFontStyle = selectedFontStyle,
                selectedBadgeKey = selectedBadgeKey,
                isRussian = isRussian,
                onColorSelected = onColorSelected,
                onPaperStyleSelected = onPaperStyleSelected,
                onFontStyleSelected = onFontStyleSelected,
                onBadgeSelected = onBadgeSelected,
                onDismiss = onDismissStyleSheet,
            )
        }
    }

    if (showOcrSheet) {
        ModalBottomSheet(
            onDismissRequest = onDismissOcrSheet,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            OcrImportSheetContent(
                openAttachmentsOnlyInArca = openAttachmentsOnlyInArca,
                isRussian = isRussian,
                allowCreateNewNote = allowCreateNewNote,
                onInsertIntoNote = { extracted ->
                    onInsertOcrText(extracted)
                    onDismissOcrSheet()
                },
                onCreateNewNote = { extracted ->
                    onCreateNewNoteFromOcr(extracted)
                    onDismissOcrSheet()
                },
                onDismiss = onDismissOcrSheet,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotesListOcrModalHost(
    visible: Boolean,
    openAttachmentsOnlyInArca: Boolean,
    isRussian: Boolean,
    onCreateNewNote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        OcrImportSheetContent(
            openAttachmentsOnlyInArca = openAttachmentsOnlyInArca,
            isRussian = isRussian,
            allowCreateNewNote = true,
            onInsertIntoNote = { extracted ->
                onCreateNewNote(extracted)
                onDismiss()
            },
            onCreateNewNote = { extracted ->
                onCreateNewNote(extracted)
                onDismiss()
            },
            onDismiss = onDismiss,
        )
    }
}
