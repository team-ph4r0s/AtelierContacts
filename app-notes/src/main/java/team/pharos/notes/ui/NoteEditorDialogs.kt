package team.pharos.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.Notebook
import team.pharos.notes.crypto.LockedNoteCrypto

private val SheetHairlineWidth = 0.5.dp
private val WikilinkListMaxHeight = 240.dp

internal enum class LockDialogMode { LOCK, UNLOCK_REMOVE }

internal enum class ArcaBlockDialogReason { NOT_INSTALLED, UNTRUSTED_SIGNATURE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteEditorModalHost(
    hasExistingNote: Boolean,
    isLocked: Boolean,
    showNotebookDialog: Boolean = false,
    notebooks: List<Notebook> = emptyList(),
    selectedNotebookId: Long = 0L,
    onSelectNotebook: (Long) -> Unit = {},
    onDismissNotebookDialog: () -> Unit = {},
    showColorDialog: Boolean = false,
    selectedColorArgb: Int = 0,
    onSelectColor: (Int) -> Unit = {},
    onDismissColorDialog: () -> Unit = {},
    showAddTagDialog: Boolean = false,
    onAddTag: (String) -> Unit = {},
    onDismissAddTagDialog: () -> Unit = {},
    showLinkDialog: Boolean = false,
    wikilinkCandidates: List<NoteItem> = emptyList(),
    resolveWikilinkColor: (NoteItem) -> Color? = { null },
    onSelectWikilinkTitle: (String) -> Unit = {},
    onInsertEmptyWikilink: () -> Unit = {},
    onDismissLinkDialog: () -> Unit = {},
    showTrashDialog: Boolean,
    onConfirmTrash: () -> Unit,
    onDismissTrashDialog: () -> Unit,
    lockDialogMode: LockDialogMode?,
    onConfirmLockPassphrase: (LockDialogMode, CharArray) -> Unit,
    onDismissLockDialog: () -> Unit,
    showTableSheet: Boolean,
    onInsertTable: (String) -> Unit,
    onDismissTableSheet: () -> Unit,
    showSketchSheet: Boolean,
    onSaveSketch: (relativePath: String, sizeBytes: Long) -> Unit,
    onDismissSketchSheet: () -> Unit,
    onSketchError: (String) -> Unit,
    showVoiceLegalDialog: Boolean,
    onAcknowledgeVoiceLegal: () -> Unit,
    onDismissVoiceLegalDialog: () -> Unit,
    showVoiceSheet: Boolean,
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onSaveVoiceMemo: (relativePath: String, sizeBytes: Long, durationMillis: Long) -> Unit,
    onDismissVoiceSheet: () -> Unit,
    showRevisionsSheet: Boolean,
    revisions: List<NoteRevision>,
    currentWordCount: Int,
    onRestoreRevision: (NoteRevision) -> Unit,
    onDismissRevisionsSheet: () -> Unit,
    pendingDeleteAttachment: NoteAttachment?,
    onConfirmDeleteAttachment: (NoteAttachment) -> Unit,
    onDismissDeleteAttachment: () -> Unit,
    arcaBlockDialogReason: ArcaBlockDialogReason?,
    onInstallArca: () -> Unit,
    onDismissArcaDialog: () -> Unit,
    showMoreFormattingSheet: Boolean = false,
    onDismissMoreFormattingSheet: () -> Unit = {},
    moreFormattingSheetTitle: String? = null,
    moreFormattingSheetContent: @Composable () -> Unit = {},
    showReminderDialog: Boolean = false,
    currentReminderAtMillis: Long? = null,
    onScheduleReminder: (Long) -> Unit = {},
    onClearReminder: () -> Unit = {},
    onDismissReminderDialog: () -> Unit = {},
) {
    if (showNotebookDialog) {
        NotebookPickerDialog(notebooks, selectedNotebookId, onSelectNotebook, onDismissNotebookDialog)
    }
    if (showColorDialog) {
        NoteColorPickerDialog(selectedColorArgb, onSelectColor, onDismissColorDialog)
    }
    if (showAddTagDialog && !isLocked) {
        AddTagDialog(onAddTag, onDismissAddTagDialog)
    }
    if (showLinkDialog) {
        WikilinkPickerDialog(
            notes = wikilinkCandidates,
            onSelectTitle = onSelectWikilinkTitle,
            onInsertEmpty = onInsertEmptyWikilink,
            onDismiss = onDismissLinkDialog,
            resolveNoteColor = resolveWikilinkColor,
        )
    }
    if (showTrashDialog && hasExistingNote) {
        ConfirmDestructiveDialog(
            title = stringResource(R.string.notes_editor_trash_confirm_title),
            body = stringResource(R.string.notes_editor_trash_confirm_body),
            confirmLabel = stringResource(R.string.notes_editor_trash),
            onConfirm = onConfirmTrash,
            onDismiss = onDismissTrashDialog,
        )
    }
    if (lockDialogMode != null && hasExistingNote) {
        NotePassphraseDialog(
            mode = lockDialogMode,
            onConfirm = { chars -> onConfirmLockPassphrase(lockDialogMode, chars) },
            onDismiss = onDismissLockDialog,
        )
    }
    if (showTableSheet) {
        EditorModalBottomSheet(onDismissTableSheet) {
            MarkdownTableEditorSheetContent(onInsertTable = onInsertTable, onDismiss = onDismissTableSheet)
        }
    }
    if (showSketchSheet && hasExistingNote) {
        EditorModalBottomSheet(onDismissSketchSheet) {
            SketchCanvasSheetContent(onSaveSketch = onSaveSketch, onDismiss = onDismissSketchSheet, onError = onSketchError)
        }
    }
    if (showVoiceLegalDialog && hasExistingNote && !isLocked) {
        VoiceRecordingLegalDisclaimerDialog(onAcknowledge = onAcknowledgeVoiceLegal, onDismiss = onDismissVoiceLegalDialog)
    }
    if (showVoiceSheet && hasExistingNote && !isLocked) {
        EditorModalBottomSheet(onDismissVoiceSheet) {
            VoiceMemoSheetContent(
                hasAudioPermission = hasAudioPermission,
                onRequestAudioPermission = onRequestAudioPermission,
                onSaveMemo = onSaveVoiceMemo,
                onDismiss = onDismissVoiceSheet,
            )
        }
    }
    if (showRevisionsSheet && hasExistingNote) {
        EditorModalBottomSheet(onDismissRevisionsSheet) {
            RevisionHistorySheetContent(
                revisions = revisions,
                currentWordCount = currentWordCount,
                onRestoreRevision = onRestoreRevision,
                onDismiss = onDismissRevisionsSheet,
            )
        }
    }
    pendingDeleteAttachment?.let { target ->
        ConfirmDestructiveDialog(
            title = stringResource(R.string.notes_editor_attachment_delete_title),
            body = stringResource(R.string.notes_editor_attachment_delete_body),
            confirmLabel = stringResource(R.string.notes_editor_attachment_delete),
            onConfirm = { onConfirmDeleteAttachment(target) },
            onDismiss = onDismissDeleteAttachment,
        )
    }
    if (arcaBlockDialogReason != null && !isLocked) {
        ArcaRequiredDialog(reason = arcaBlockDialogReason, onInstall = onInstallArca, onDismiss = onDismissArcaDialog)
    }
    if (showReminderDialog && hasExistingNote) {
        NoteReminderDialog(
            currentReminderAtMillis = currentReminderAtMillis,
            onScheduleReminder = onScheduleReminder,
            onClearReminder = onClearReminder,
            onDismiss = onDismissReminderDialog,
        )
    }
    if (showMoreFormattingSheet) {
        EditorModalBottomSheet(onDismissMoreFormattingSheet) {
            if (moreFormattingSheetTitle != null) {
                FormattingSheetHeader(title = moreFormattingSheetTitle, onDismiss = onDismissMoreFormattingSheet)
                HorizontalDivider(thickness = SheetHairlineWidth, color = PharosTheme.colors.hairline)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding(),
                ) {
                    moreFormattingSheetContent()
                }
            } else {
                moreFormattingSheetContent()
            }
        }
    }
}

@Composable
internal fun ArcaRequiredDialog(
    reason: ArcaBlockDialogReason,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isUntrusted = reason == ArcaBlockDialogReason.UNTRUSTED_SIGNATURE
    val isRussian = rememberIsRussianLocale()
    val bodyText = when {
        isUntrusted -> stringResource(R.string.notes_arca_dialog_body_untrusted)
        isRussian -> "PharosNotes открывает файловые вложения только через Arca — изолированный просмотрщик без разрешений и доступа к сети. Arca не установлен на устройстве, поэтому вложение не передано другому приложению."
        else -> "PharosNotes opens file attachments only in Arca — an isolated viewer with no permissions or network access. Arca is not installed on this device, so this attachment was not handed to another app."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = if (isUntrusted) {
            { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = PharosTheme.colors.danger) }
        } else null,
        title = {
            DialogTitleText(
                text = stringResource(
                    if (isUntrusted) R.string.notes_arca_dialog_title_untrusted
                    else R.string.notes_arca_dialog_title_missing,
                ),
                maxLines = 3,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                PharosPrivacyShield(enabled = true)
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            DialogActionButton(
                text = stringResource(
                    if (isUntrusted) R.string.notes_arca_dialog_reinstall_cta
                    else R.string.notes_arca_dialog_install_cta,
                ),
                textColor = if (isUntrusted) PharosTheme.colors.danger else MaterialTheme.colorScheme.primary,
                onClick = onInstall,
            )
        },
        dismissButton = {
            DialogActionButton(text = stringResource(R.string.notes_arca_dialog_dismiss), onClick = onDismiss)
        },
    )
}

@Composable
internal fun NotebookPickerDialog(
    notebooks: List<Notebook>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitleText(stringResource(R.string.notes_editor_notebook_picker_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                notebooks.forEach { notebook ->
                    val swatch = if (notebook.colorArgb != 0) Color(notebook.colorArgb)
                    else MaterialTheme.colorScheme.primary
                    PickerOptionRow(
                        label = notebook.name,
                        isSelected = notebook.id == selectedId,
                        onClick = { onSelect(notebook.id) },
                        leading = { Box(Modifier.size(12.dp).clip(CircleShape).background(swatch)) },
                    )
                }
            }
        },
        confirmButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), onDismiss) },
    )
}

@Composable
internal fun NoteColorPickerDialog(
    selectedColorArgb: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitleText(stringResource(R.string.notes_editor_color_label)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                NoteTintOptions.forEach { option ->
                    PickerOptionRow(
                        label = stringResource(option.labelRes),
                        isSelected = option.colorArgb == selectedColorArgb,
                        onClick = { onSelect(option.colorArgb) },
                        leading = {
                            val swatchMod = Modifier.size(20.dp).clip(CircleShape)
                            if (option.colorArgb == 0) {
                                Box(swatchMod.border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
                            } else {
                                Box(swatchMod.background(Color(option.colorArgb)))
                            }
                        },
                    )
                }
            }
        },
        confirmButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), onDismiss) },
    )
}

@Composable
internal fun AddTagDialog(
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val canSubmit = input.trim().removePrefix("#").isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitleText(stringResource(R.string.notes_editor_add_tag_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Tag, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.notes_editor_tag_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canSubmit) onAdd(input) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            DialogActionButton(stringResource(R.string.notes_editor_add), onClick = { onAdd(input) }, enabled = canSubmit)
        },
        dismissButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), onDismiss) },
    )
}

@Composable
internal fun WikilinkPickerDialog(
    notes: List<NoteItem>,
    onSelectTitle: (String) -> Unit,
    onInsertEmpty: () -> Unit,
    onDismiss: () -> Unit,
    resolveNoteColor: (NoteItem) -> Color? = { null },
) {
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(notes, query) {
        val needle = query.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) notes else notes.filter { it.title.lowercase(Locale.ROOT).contains(needle) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitleText(stringResource(R.string.notes_editor_link_picker_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.notes_editor_link_search_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = WikilinkListMaxHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = stringResource(R.string.notes_editor_link_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = PharosSpacing.sm),
                        )
                    } else {
                        filtered.forEach { note ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = PharosSpacing.minTouchTarget)
                                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                                    .clickable(role = Role.Button, onClick = { onSelectTitle(note.title) })
                                    .padding(horizontal = PharosSpacing.xs, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = resolveNoteColor(note) ?: MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = note.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { DialogActionButton(stringResource(R.string.notes_editor_link_insert_empty), onInsertEmpty) },
        dismissButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), onDismiss) },
    )
}

@Composable
internal fun NotePassphraseDialog(
    mode: LockDialogMode,
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    val isLocking = mode == LockDialogMode.LOCK
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    val minLen = LockedNoteCrypto.MIN_PASSPHRASE_LENGTH
    val tooShort = passphrase.isNotEmpty() && passphrase.length < minLen
    val mismatch = isLocking && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val canSubmit = passphrase.length >= minLen && (!isLocking || passphrase == confirmPassphrase)

    fun clearAndDismiss() {
        passphrase = ""
        confirmPassphrase = ""
        onDismiss()
    }

    fun submitIfValid() {
        if (!canSubmit) return
        val chars = passphrase.toCharArray()
        passphrase = ""
        confirmPassphrase = ""
        onConfirm(chars)
    }

    AlertDialog(
        onDismissRequest = ::clearAndDismiss,
        title = {
            DialogTitleText(
                stringResource(if (isLocking) R.string.notes_editor_lock_title else R.string.notes_editor_unlock_title),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                PharosPrivacyShield(enabled = true)
                Text(
                    text = if (isLocking) stringResource(R.string.notes_editor_lock_desc, minLen)
                    else stringResource(R.string.notes_editor_unlock_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val visual = if (showSecret) VisualTransformation.None else PasswordVisualTransformation()
                val toggleDesc = stringResource(
                    if (showSecret) R.string.notes_editor_passphrase_hide else R.string.notes_editor_passphrase_show,
                )
                PassphraseInputField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = stringResource(R.string.notes_editor_passphrase_label),
                    visualTransformation = visual,
                    imeAction = if (isLocking) ImeAction.Next else ImeAction.Done,
                    onDone = { if (!isLocking) submitIfValid() },
                    errorText = if (tooShort) stringResource(R.string.notes_editor_passphrase_too_short, minLen) else null,
                    trailingIcon = {
                        IconButton(onClick = { showSecret = !showSecret }, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                            Icon(
                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = toggleDesc,
                            )
                        }
                    },
                )
                if (isLocking) {
                    PassphraseInputField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = stringResource(R.string.notes_editor_passphrase_confirm_label),
                        visualTransformation = visual,
                        imeAction = ImeAction.Done,
                        onDone = ::submitIfValid,
                        errorText = if (mismatch) stringResource(R.string.notes_editor_passphrase_mismatch) else null,
                    )
                }
            }
        },
        confirmButton = {
            DialogActionButton(
                text = stringResource(
                    if (isLocking) R.string.notes_editor_lock_confirm else R.string.notes_editor_unlock_confirm,
                ),
                enabled = canSubmit,
                onClick = ::submitIfValid,
            )
        },
        dismissButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), ::clearAndDismiss) },
    )
}

@Composable
private fun PassphraseInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visualTransformation: VisualTransformation,
    imeAction: ImeAction,
    onDone: () -> Unit,
    errorText: String?,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(text = label) },
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        isError = errorText != null,
        supportingText = errorText?.let { msg -> { Text(text = msg) } },
        trailingIcon = trailingIcon,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ConfirmDestructiveDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitleText(title) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { DialogActionButton(confirmLabel, onConfirm, textColor = PharosTheme.colors.danger) },
        dismissButton = { DialogActionButton(stringResource(R.string.notes_editor_cancel), onDismiss) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorModalBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        content = content,
    )
}

@Composable
private fun FormattingSheetHeader(
    title: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.md, end = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.notes_action_close))
        }
    }
}

@Composable
private fun PickerOptionRow(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = isSelected }
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        leading()
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (isSelected) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun DialogTitleText(
    text: String,
    maxLines: Int = 2,
) {
    Text(text = text, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun DialogActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    textColor: Color = Color.Unspecified,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    ) {
        Text(text = text, color = textColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun rememberIsRussianLocale(): Boolean {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        val locale = configuration.locales.get(0) ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }
}
