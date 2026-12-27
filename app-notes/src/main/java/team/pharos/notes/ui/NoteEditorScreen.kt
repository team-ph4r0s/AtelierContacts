package team.pharos.notes.ui

import android.content.ClipData
import android.content.Intent
import android.os.SystemClock
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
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
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.common.IdempotentActionGuard
import team.pharos.design.PharosAppAccent
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.ArcaInstallStatus
import team.pharos.interop.ArcaOpenResult
import team.pharos.interop.ArcaSafeOpener
import team.pharos.notes.R
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.CalloutKind
import team.pharos.notes.core.MarkdownBlock
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.core.normalizeLinkTag
import team.pharos.notes.core.resolveWikilinkColorArgb
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.media.DEFAULT_WAVEFORM_BAR_COUNT
import team.pharos.notes.media.NoteAttachmentHelper
import team.pharos.notes.media.VoiceMemoPlayer
import team.pharos.notes.media.VoiceWaveformExtractor

private val HairlineWidth = 0.5.dp
private val TopBarHeight = 60.dp
private val ToolbarHeight = 48.dp
private val FooterHeight = 36.dp
private val IndentStepDp = 22.dp
private val MaxIndentLevel = 6
private val CalloutRailWidth = 3.dp
private val TableCellMinWidth = 104.dp
private val TableCellMaxWidth = 220.dp
private val BodyEditorialLineHeight = 25.sp
private val LightWashAlpha = 0.055f
private val DarkWashAlpha = 0.11f
private const val MAX_UNDO_HISTORY = 50
private const val MAX_SAVEABLE_TEXT_CHARS = 120_000
private const val SAVE_DEBOUNCE_MS = 450L
private const val PIN_DEBOUNCE_MS = 350L
private const val VOICE_PLAYBACK_POLL_MS = 50L
private const val ATTACHMENT_VOICE_PREFIX = "attachments/"

private data class NoteTintOption(
    val colorArgb: Int,
    val labelRes: Int,
)

private val NoteTintOptions = listOf(
    NoteTintOption(0, R.string.notes_editor_color_default),
    NoteTintOption(0xFF9C580C.toInt(), R.string.notes_editor_color_amber),
    NoteTintOption(0xFF1D5BD6.toInt(), R.string.notes_editor_color_cobalt),
    NoteTintOption(0xFF0B7550.toInt(), R.string.notes_editor_color_emerald),
    NoteTintOption(0xFF0B7A8C.toInt(), R.string.notes_editor_color_teal),
    NoteTintOption(0xFF6B3FA0.toInt(), R.string.notes_editor_color_plum),
    NoteTintOption(0xFF475569.toInt(), R.string.notes_editor_color_slate),
)

private data class SavedEditorSnapshot(
    val title: String,
    val body: String,
    val notebookId: Long,
    val tags: List<String>,
    val colorArgb: Int,
    val isPinned: Boolean,
)

private enum class LockDialogMode {
    LOCK,
    UNLOCK_REMOVE,
}

private enum class ArcaBlockDialogReason {
    NOT_INSTALLED,
    UNTRUSTED_SIGNATURE,
}

private class PreviewBlockCache {
    var source: String? = null
    var blocks: List<MarkdownBlock> = emptyList()
}

private val InlineHexColorRegex = Regex("""^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$""")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    initialNote: NoteItem?,
    initialPlaintext: String,
    unlockedPassphrase: CharArray?,
    notebooks: List<Notebook>,
    allNotes: List<NoteItem>,
    onSave: (note: NoteItem, plaintext: String, createRevision: Boolean) -> Unit,
    onLockNote: (noteId: Long, passphrase: CharArray) -> Unit,
    onUnlockRemoveLock: (noteId: Long, passphrase: CharArray) -> Unit,
    onTogglePin: (NoteItem) -> Unit,
    onArchive: (NoteItem) -> Unit,
    onTrash: (NoteItem) -> Unit,
    onNavigateToWikilink: (targetTitle: String) -> Unit,
    onDismiss: () -> Unit,
    allTags: List<String> = emptyList(),
    revisions: List<NoteRevision> = emptyList(),
    attachments: List<NoteAttachment> = emptyList(),
    hasAudioPermission: Boolean = false,
    onRequestAudioPermission: () -> Unit = {},
    voiceRecordingLegalConsentAcknowledged: Boolean = false,
    onAcknowledgeVoiceRecordingLegalConsent: () -> Unit = {},
    onPickPhoto: () -> Unit = {},
    onSaveSketch: (relativePath: String, sizeBytes: Long) -> Unit = { _, _ -> },
    onSaveVoiceMemo: (relativePath: String, sizeBytes: Long, durationMillis: Long) -> Unit = { _, _, _ -> },
    onDeleteAttachment: (NoteAttachment) -> Unit = {},
    onExportNote: (NoteExportFormat) -> Unit = {},
    onOpenBacklinks: () -> Unit = {},
    onError: (String) -> Unit = {},
    onOpenMarkdownCheatSheet: () -> Unit = {},
    onPreviewAttachment: ((NoteAttachment) -> Unit)? = null,
    onCreateCalendarEvent: (title: String) -> Unit = {},
    onSendViaMessages: (title: String, body: String) -> Unit = { _, _ -> },
    onOpenOrCreateContact: (title: String, body: String, tags: List<String>) -> Unit = { _, _, _ -> },
    onOpenFiles: () -> Unit = {},
    linkColorState: NoteLinkColorState = NoteLinkColorState(),
    openAttachmentsOnlyInArca: Boolean = true,
    arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    onInstallArcaInSuite: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val explicitUid = initialNote?.uid?.trim()?.takeIf { it.isNotEmpty() }
    val explicitId = initialNote?.id?.takeIf { it > 0L } ?: 0L
    val fallbackDraftUid = rememberSaveable(explicitUid, explicitId) {
        explicitUid ?: "${UUID.randomUUID()}@pharos.local"
    }
    val sessionKey = explicitUid ?: fallbackDraftUid
    val draftUid = sessionKey

    var persistedNoteId by rememberSaveable(sessionKey) {
        mutableLongStateOf(explicitId)
    }
    LaunchedEffect(explicitId) {
        if (explicitId > 0L && persistedNoteId != explicitId) {
            persistedNoteId = explicitId
        }
    }

    val isLocked = initialNote?.isLocked == true || initialNote?.hasEncryptedPayload == true
    val isArchived = initialNote?.isArchived == true
    val currentIsLocked = rememberUpdatedState(isLocked)
    val currentInitialPlaintext = rememberUpdatedState(initialPlaintext)

    val defaultNotebookId = remember(notebooks, initialNote?.notebookId) {
        initialNote?.notebookId?.takeIf { id -> notebooks.any { it.id == id } }
            ?: notebooks.firstOrNull { it.isDefault }?.id
            ?: notebooks.firstOrNull()?.id
            ?: 0L
    }

    val initialNotebookId = initialNote?.notebookId?.takeIf { id -> notebooks.any { it.id == id } }
        ?: defaultNotebookId
    val initialTags = if (isLocked) emptyList() else initialNote?.tags.orEmpty()

    val bodyFieldSaver = remember(sessionKey) {
        Saver<TextFieldValue, List<Any>>(
            save = { value ->
                if (currentIsLocked.value) {
                    // Keep decrypted locked-note text out of Android's saved-state Bundle.
                    null
                } else {
                    val start = value.selection.start.coerceIn(0, value.text.length)
                    val end = value.selection.end.coerceIn(0, value.text.length)
                    when {
                        value.text == currentInitialPlaintext.value -> listOf(true, start, end)
                        value.text.length <= MAX_SAVEABLE_TEXT_CHARS -> listOf(false, value.text, start, end)
                        else -> null
                    }
                }
            },
            restore = { saved ->
                val matchesInitial = saved.getOrNull(0) as? Boolean ?: return@Saver null
                if (matchesInitial) {
                    val fallback = currentInitialPlaintext.value
                    val start = ((saved.getOrNull(1) as? Int) ?: fallback.length).coerceIn(0, fallback.length)
                    val end = ((saved.getOrNull(2) as? Int) ?: start).coerceIn(0, fallback.length)
                    TextFieldValue(text = fallback, selection = TextRange(start, end))
                } else {
                    val text = saved.getOrNull(1) as? String ?: return@Saver null
                    val start = ((saved.getOrNull(2) as? Int) ?: text.length).coerceIn(0, text.length)
                    val end = ((saved.getOrNull(3) as? Int) ?: start).coerceIn(0, text.length)
                    TextFieldValue(text = text, selection = TextRange(start, end))
                }
            },
        )
    }

    val tagsSaver = remember(sessionKey) {
        Saver<List<String>, ArrayList<String>>(
            save = { value ->
                if (currentIsLocked.value) null else ArrayList(value)
            },
            restore = { saved -> saved.toList() },
        )
    }

    val snapshotSaver = remember(sessionKey) {
        listSaver<SavedEditorSnapshot, Any?>(
            save = { snapshot ->
                if (currentIsLocked.value) {
                    emptyList()
                } else {
                    val savedBody: String? = when {
                        snapshot.body == currentInitialPlaintext.value -> null
                        snapshot.body.length <= MAX_SAVEABLE_TEXT_CHARS -> snapshot.body
                        else -> null
                    }
                    listOf(
                        snapshot.title,
                        savedBody,
                        snapshot.notebookId,
                        ArrayList(snapshot.tags),
                        snapshot.colorArgb,
                        snapshot.isPinned,
                    )
                }
            },
            restore = { list ->
                if (list.size < 6) {
                    null
                } else {
                    @Suppress("UNCHECKED_CAST")
                    SavedEditorSnapshot(
                        title = list[0] as? String ?: "",
                        body = (list[1] as? String) ?: currentInitialPlaintext.value,
                        notebookId = list[2] as? Long ?: 0L,
                        tags = (list[3] as? List<String>).orEmpty(),
                        colorArgb = list[4] as? Int ?: 0,
                        isPinned = list[5] as? Boolean ?: false,
                    )
                }
            },
        )
    }

    var title by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.title.orEmpty()) }
    var bodyField by rememberSaveable(sessionKey, stateSaver = bodyFieldSaver) {
        mutableStateOf(
            TextFieldValue(
                text = initialPlaintext,
                selection = TextRange(initialPlaintext.length)
            )
        )
    }
    var selectedNotebookId by rememberSaveable(sessionKey) {
        mutableLongStateOf(initialNotebookId)
    }
    var tags by rememberSaveable(sessionKey, stateSaver = tagsSaver) { mutableStateOf(initialTags) }
    var colorArgb by rememberSaveable(sessionKey) { mutableIntStateOf(initialNote?.colorArgb ?: 0) }
    var isPinned by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.isPinned ?: false) }
    var isPreviewMode by rememberSaveable(sessionKey) { mutableStateOf(false) }

    var savedSnapshot by rememberSaveable(sessionKey, stateSaver = snapshotSaver) {
        mutableStateOf(
            SavedEditorSnapshot(
                title = initialNote?.title.orEmpty(),
                body = initialPlaintext,
                notebookId = initialNotebookId,
                tags = initialTags,
                colorArgb = initialNote?.colorArgb ?: 0,
                isPinned = initialNote?.isPinned ?: false,
            )
        )
    }

    LaunchedEffect(defaultNotebookId, notebooks) {
        if (selectedNotebookId <= 0L && defaultNotebookId > 0L) {
            selectedNotebookId = defaultNotebookId
            if (savedSnapshot.notebookId <= 0L) {
                savedSnapshot = savedSnapshot.copy(notebookId = defaultNotebookId)
            }
        } else if (
            selectedNotebookId > 0L &&
            notebooks.isNotEmpty() &&
            notebooks.none { it.id == selectedNotebookId }
        ) {
            selectedNotebookId = defaultNotebookId
        }
    }

    // Keep local pin state synchronized with the authoritative DB row when observed in allNotes.
    val authoritativeNote = remember(allNotes, persistedNoteId) {
        if (persistedNoteId > 0L) allNotes.firstOrNull { it.id == persistedNoteId } else null
    }
    LaunchedEffect(authoritativeNote?.id, authoritativeNote?.isPinned) {
        val dbPinned = authoritativeNote?.isPinned ?: return@LaunchedEffect
        if (isPinned != dbPinned) {
            isPinned = dbPinned
        }
        if (savedSnapshot.isPinned != dbPinned) {
            savedSnapshot = savedSnapshot.copy(isPinned = dbPinned)
        }
    }

    // Ensure sensitive decrypted tags are never surfaced while a note is locked.
    LaunchedEffect(isLocked) {
        if (isLocked && tags.isNotEmpty()) {
            tags = emptyList()
            savedSnapshot = savedSnapshot.copy(tags = emptyList())
        }
    }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showTrashDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showNotebookDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showColorDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showAddTagDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showLinkDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showTableSheet by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showSketchSheet by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showVoiceSheet by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showVoiceLegalDialog by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var showRevisionsSheet by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var pendingDeleteAttachmentId by rememberSaveable(sessionKey) { mutableStateOf<Long?>(null) }
    var arcaBlockDialogReasonName by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    val arcaBlockDialogReason = arcaBlockDialogReasonName?.let { name ->
        ArcaBlockDialogReason.entries.firstOrNull { it.name == name }
    }
    var lockDialogModeName by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    val lockDialogMode = lockDialogModeName?.let { name ->
        LockDialogMode.entries.firstOrNull { it.name == name }
    }
    val pendingDeleteAttachment = remember(attachments, pendingDeleteAttachmentId) {
        val targetId = pendingDeleteAttachmentId ?: return@remember null
        attachments.firstOrNull { it.id == targetId }
    }

    var undoStack by remember(sessionKey) { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var redoStack by remember(sessionKey) { mutableStateOf<List<TextFieldValue>>(emptyList()) }

    val saveActionGuard = remember(sessionKey) { IdempotentActionGuard() }
    val pinActionGuard = remember(sessionKey) { IdempotentActionGuard() }
    var lastManualSaveElapsedMs by remember(sessionKey) { mutableLongStateOf(0L) }
    var lastPinToggleElapsedMs by remember(sessionKey) { mutableLongStateOf(0L) }

    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val editScrollState = rememberScrollState()
    val previewScrollState = rememberScrollState()
    val isRussian = remember(configuration) {
        val locale = configuration.locales.get(0) ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }
    val markdownCheatSheetDesc = if (isRussian) {
        "Справка по форматированию Markdown"
    } else {
        "Markdown formatting guide"
    }
    val haptics = rememberPharosHaptics()
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainScope = rememberCoroutineScope()
    val voicePlayer = remember { VoiceMemoPlayer() }
    var activeVoiceAttachmentId by remember(sessionKey) { mutableStateOf<Long?>(null) }
    var isVoicePlaying by remember(sessionKey) { mutableStateOf(false) }
    var isVoicePaused by remember(sessionKey) { mutableStateOf(false) }
    var voicePositionMs by remember(sessionKey) { mutableIntStateOf(0) }
    var voiceDurationMs by remember(sessionKey) { mutableLongStateOf(0L) }
    var voicePlaybackSpeed by remember(sessionKey) { mutableFloatStateOf(VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED) }

    val resetVoiceUiState: () -> Unit = {
        activeVoiceAttachmentId = null
        isVoicePlaying = false
        isVoicePaused = false
        voicePositionMs = 0
        voiceDurationMs = 0L
    }

    val stopVoicePlayback: () -> Unit = {
        voicePlayer.stop()
        voicePlaybackSpeed = VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED
        resetVoiceUiState()
    }

    LaunchedEffect(isVoicePlaying, activeVoiceAttachmentId) {
        if (!isVoicePlaying || activeVoiceAttachmentId == null) return@LaunchedEffect
        while (isVoicePlaying && activeVoiceAttachmentId != null) {
            if (!voicePlayer.isPlaying()) {
                if (!voicePlayer.isPaused()) {
                    resetVoiceUiState()
                } else {
                    isVoicePlaying = false
                    isVoicePaused = true
                }
                break
            }
            voicePositionMs = voicePlayer.currentPositionMs()
            val playerDuration = voicePlayer.durationMs().toLong()
            if (playerDuration > 0L) {
                voiceDurationMs = playerDuration
            }
            delay(VOICE_PLAYBACK_POLL_MS)
        }
    }

    LaunchedEffect(isLocked) {
        if (isLocked) {
            showVoiceLegalDialog = false
            showVoiceSheet = false
            arcaBlockDialogReasonName = null
            if (activeVoiceAttachmentId != null || isVoicePlaying || isVoicePaused) {
                stopVoicePlayback()
            }
        }
    }

    LaunchedEffect(arcaStatus) {
        if (arcaStatus is ArcaInstallStatus.InstalledOfficial) {
            arcaBlockDialogReasonName = null
        }
    }

    DisposableEffect(lifecycleOwner, voicePlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                voicePlayer.release()
                voicePlaybackSpeed = VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED
                resetVoiceUiState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(sessionKey) {
        onDispose {
            resetVoiceUiState()
            voicePlayer.release()
        }
    }

    val saveFirstHint = stringResource(R.string.notes_editor_save_first_hint)
    val attachmentOpenError = stringResource(R.string.notes_editor_attachment_open_error)
    val voiceMissingFileError = stringResource(R.string.notes_voice_error_missing_file)
    val voicePlaybackError = stringResource(R.string.notes_voice_error_playback)
    val shareAttachmentTitle = stringResource(R.string.notes_editor_attachment_share)

    val bodyText = bodyField.text
    val visibleTags = if (isLocked) emptyList() else tags
    val isDirty = remember(title, bodyText, selectedNotebookId, visibleTags, colorArgb, isPinned, savedSnapshot) {
        title != savedSnapshot.title ||
            bodyText != savedSnapshot.body ||
            selectedNotebookId != savedSnapshot.notebookId ||
            visibleTags != savedSnapshot.tags ||
            colorArgb != savedSnapshot.colorArgb ||
            isPinned != savedSnapshot.isPinned
    }
    val hasNoteContent = title.isNotBlank() || bodyText.isNotBlank()
    val hasExistingNote = persistedNoteId > 0L

    fun buildCurrentNote(
        pinnedOverride: Boolean = isPinned,
        archivedOverride: Boolean = isArchived,
        trashedOverride: Boolean = initialNote?.isTrashed ?: false,
        trashedAtMillisOverride: Long? = initialNote?.trashedAtMillis,
    ): NoteItem {
        val now = System.currentTimeMillis()
        val resolvedNotebookId = if (selectedNotebookId > 0L) selectedNotebookId else defaultNotebookId
        return NoteItem(
            id = persistedNoteId,
            uid = draftUid,
            notebookId = resolvedNotebookId,
            title = title.trim(),
            contentMarkdown = if (isLocked) "" else bodyText,
            tags = if (isLocked) emptyList() else tags,
            colorArgb = colorArgb,
            isPinned = pinnedOverride,
            isArchived = archivedOverride,
            isTrashed = trashedOverride,
            isLocked = isLocked,
            hasEncryptedPayload = initialNote?.hasEncryptedPayload ?: false,
            createdAtMillis = initialNote?.createdAtMillis?.takeIf { it > 0L } ?: now,
            updatedAtMillis = now,
            trashedAtMillis = trashedAtMillisOverride,
        )
    }

    fun persistNote(
        createRevision: Boolean,
        archivedOverride: Boolean = isArchived,
        trashedOverride: Boolean = initialNote?.isTrashed ?: false,
        trashedAtMillisOverride: Long? = initialNote?.trashedAtMillis,
    ): Boolean {
        // Never write plaintext for a locked note without an existing persisted row bound to an active session.
        if (isLocked && !hasExistingNote) return false
        val snapshotNote = buildCurrentNote(
            archivedOverride = archivedOverride,
            trashedOverride = trashedOverride,
            trashedAtMillisOverride = trashedAtMillisOverride,
        )
        onSave(snapshotNote, bodyText, createRevision)
        savedSnapshot = SavedEditorSnapshot(
            title = title,
            body = bodyText,
            notebookId = selectedNotebookId,
            tags = if (isLocked) emptyList() else tags,
            colorArgb = colorArgb,
            isPinned = isPinned,
        )
        return true
    }

    fun saveDirtyBeforeLeave(
        createRevision: Boolean = false,
        archivedOverride: Boolean = isArchived,
        trashedOverride: Boolean = initialNote?.isTrashed ?: false,
        trashedAtMillisOverride: Long? = initialNote?.trashedAtMillis,
    ) {
        if (isDirty && hasNoteContent && (!isLocked || hasExistingNote)) {
            persistNote(
                createRevision = createRevision,
                archivedOverride = archivedOverride,
                trashedOverride = trashedOverride,
                trashedAtMillisOverride = trashedAtMillisOverride,
            )
        }
    }

    fun handleManualSave() {
        val now = SystemClock.elapsedRealtime()
        if (lastManualSaveElapsedMs > 0L && now - lastManualSaveElapsedMs < SAVE_DEBOUNCE_MS) return
        saveActionGuard.runOrSkip {
            lastManualSaveElapsedMs = now
            val saved = persistNote(createRevision = true)
            if (saved) {
                haptics.confirm()
            } else {
                haptics.warning()
            }
        }
    }

    fun handleTogglePin() {
        val now = SystemClock.elapsedRealtime()
        if (lastPinToggleElapsedMs > 0L && now - lastPinToggleElapsedMs < PIN_DEBOUNCE_MS) return
        pinActionGuard.runOrSkip {
            lastPinToggleElapsedMs = now
            haptics.tick()
            val previousPinned = isPinned
            val nextPinned = !previousPinned
            isPinned = nextPinned
            if (hasExistingNote) {
                // Pass un-flipped state: NotesViewModel.togglePin flips the authoritative DB value.
                onTogglePin(buildCurrentNote(pinnedOverride = previousPinned))
                savedSnapshot = savedSnapshot.copy(isPinned = nextPinned)
            }
        }
    }

    fun handleBack() {
        saveDirtyBeforeLeave(createRevision = false)
        onDismiss()
    }

    BackHandler(onBack = ::handleBack)

    val isDark = PharosTheme.colors.isDark
    val baseBackground = MaterialTheme.colorScheme.background
    val editorBackground = remember(baseBackground, colorArgb, isDark) {
        if (colorArgb == 0) {
            baseBackground
        } else {
            Color(colorArgb).copy(alpha = if (isDark) DarkWashAlpha else LightWashAlpha)
                .compositeOver(baseBackground)
        }
    }

    val selectedNotebook = remember(notebooks, selectedNotebookId) {
        notebooks.firstOrNull { it.id == selectedNotebookId }
            ?: notebooks.firstOrNull { it.isDefault }
            ?: notebooks.firstOrNull()
    }
    val defaultAccentInk = PharosTheme.colors.accentInk
    val wikilinkColorResolver = remember(
        persistedNoteId,
        draftUid,
        visibleTags,
        selectedNotebook?.colorArgb,
        allNotes,
        linkColorState,
        defaultAccentInk,
    ) {
        { targetTitle: String ->
            val argb = resolveWikilinkColorArgb(
                targetTitle = targetTitle,
                sourceNoteId = persistedNoteId,
                sourceUid = draftUid,
                sourceTags = visibleTags,
                sourceNotebookColor = selectedNotebook?.colorArgb ?: 0,
                allNotes = allNotes,
                linkColorState = linkColorState,
            )
            if (argb != 0) Color(argb) else defaultAccentInk
        }
    }
    val tagColorResolver = remember(linkColorState.tagColors, defaultAccentInk) {
        { tag: String ->
            val argb = linkColorState.tagColors[normalizeLinkTag(tag)] ?: 0
            if (argb != 0) Color(argb) else defaultAccentInk
        }
    }
    val wordCount = remember(bodyText) { WikilinkParser.countWords(bodyText) }
    val readingMinutes = remember(bodyText) { WikilinkParser.estimateReadingMinutes(bodyText) }
    val checklistStats = remember(bodyText) { WikilinkParser.countChecklist(bodyText) }
    val previewBlockCache = remember(sessionKey) { PreviewBlockCache() }
    val parsedBlocks = remember(bodyText, isPreviewMode) {
        if (!isPreviewMode) {
            previewBlockCache.blocks
        } else if (previewBlockCache.source == bodyText) {
            previewBlockCache.blocks
        } else {
            MarkdownBlockParser.parseBlocks(bodyText).also {
                previewBlockCache.source = bodyText
                previewBlockCache.blocks = it
            }
        }
    }

    fun updateBodyField(next: TextFieldValue, recordUndo: Boolean = true) {
        if (recordUndo && next.text != bodyField.text) {
            undoStack = (undoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
            redoStack = emptyList()
        }
        bodyField = next
    }

    fun performUndo() {
        val previous = undoStack.lastOrNull() ?: return
        haptics.tick()
        undoStack = undoStack.dropLast(1)
        redoStack = (redoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
        bodyField = previous
    }

    fun performRedo() {
        val next = redoStack.lastOrNull() ?: return
        haptics.tick()
        redoStack = redoStack.dropLast(1)
        undoStack = (undoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
        bodyField = next
    }

    fun requireSavedNoteOrHint(action: () -> Unit) {
        if (hasExistingNote) {
            action()
        } else {
            haptics.warning()
            onError(saveFirstHint)
        }
    }

    fun applyWrap(prefix: String, suffix: String) {
        val (updated, range) = MarkdownBlockParser.insertAroundSelection(
            text = bodyField.text,
            selStart = bodyField.selection.min,
            selEnd = bodyField.selection.max,
            prefix = prefix,
            suffix = suffix
        )
        val safeStart = range.first.coerceIn(0, updated.length)
        val safeEnd = range.last.coerceIn(safeStart, updated.length)
        updateBodyField(TextFieldValue(text = updated, selection = TextRange(safeStart, safeEnd)))
    }

    fun applyLinePrefix(prefix: String) {
        val (updated, cursor) = MarkdownBlockParser.prefixCurrentLine(
            text = bodyField.text,
            cursor = bodyField.selection.min,
            prefix = prefix
        )
        val safeCursor = cursor.coerceIn(0, updated.length)
        updateBodyField(TextFieldValue(text = updated, selection = TextRange(safeCursor)))
    }

    fun applyDivider() {
        val current = bodyField.text
        val start = bodyField.selection.min.coerceIn(0, current.length)
        val needsLeadingNewline = start > 0 && current[start - 1] != '\n'
        val insertion = buildString {
            if (needsLeadingNewline) append('\n')
            append("---\n")
        }
        val (updated, range) = MarkdownBlockParser.insertAroundSelection(
            text = current,
            selStart = start,
            selEnd = bodyField.selection.max,
            prefix = insertion,
            suffix = ""
        )
        val cursor = range.last.coerceIn(0, updated.length)
        updateBodyField(TextFieldValue(text = updated, selection = TextRange(cursor)))
    }

    fun insertBlockMarkdown(markdown: String) {
        val current = bodyField.text
        val start = bodyField.selection.min.coerceIn(0, current.length)
        val end = bodyField.selection.max.coerceIn(start, current.length)
        val leading = when {
            start == 0 -> ""
            current[start - 1] == '\n' && (start < 2 || current[start - 2] == '\n') -> ""
            current[start - 1] == '\n' -> "\n"
            else -> "\n\n"
        }
        val trailing = if (end < current.length && current[end] == '\n') "\n" else "\n\n"
        val insertion = "$leading$markdown$trailing"
        val updated = buildString(current.length + insertion.length) {
            append(current, 0, start)
            append(insertion)
            append(current, end, current.length)
        }
        val cursor = (start + insertion.length).coerceIn(0, updated.length)
        updateBodyField(TextFieldValue(text = updated, selection = TextRange(cursor)))
    }

    fun handleVoiceCompletion(attachmentId: Long) {
        mainScope.launch(Dispatchers.Main.immediate) {
            if (activeVoiceAttachmentId == attachmentId) {
                isVoicePlaying = false
                isVoicePaused = false
                voicePositionMs = 0
                activeVoiceAttachmentId = null
                voiceDurationMs = 0L
            }
        }
    }

    fun handleVoicePlayPause(attachment: NoteAttachment) {
        if (isLocked) return
        val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(context, attachment.relativePath)
        if (file == null || !file.isFile) {
            haptics.warning()
            if (activeVoiceAttachmentId == attachment.id) {
                stopVoicePlayback()
            }
            onError(voiceMissingFileError)
            return
        }

        if (activeVoiceAttachmentId == attachment.id && isVoicePlaying) {
            haptics.tick()
            voicePlayer.pause()
            voicePositionMs = voicePlayer.currentPositionMs()
            isVoicePlaying = false
            isVoicePaused = true
            return
        }

        val isResumingSame = activeVoiceAttachmentId == attachment.id && isVoicePaused
        val started = voicePlayer.play(file) {
            handleVoiceCompletion(attachment.id)
        }
        if (started) {
            haptics.tick()
            if (!isResumingSame) {
                voicePositionMs = 0
            }
            activeVoiceAttachmentId = attachment.id
            voiceDurationMs = maxOf(
                attachment.durationMillis ?: 0L,
                voicePlayer.durationMs().toLong(),
            ).coerceAtLeast(0L)
            isVoicePlaying = true
            isVoicePaused = false
        } else {
            haptics.warning()
            resetVoiceUiState()
            onError(voicePlaybackError)
        }
    }

    fun handleVoiceSeek(attachment: NoteAttachment, fraction: Float) {
        if (isLocked) return
        val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(context, attachment.relativePath)
        if (file == null || !file.isFile) {
            haptics.warning()
            onError(voiceMissingFileError)
            return
        }
        val knownDuration = if (activeVoiceAttachmentId == attachment.id) {
            maxOf(attachment.durationMillis ?: 0L, voiceDurationMs, voicePlayer.durationMs().toLong())
        } else {
            attachment.durationMillis ?: 0L
        }.coerceAtLeast(0L)
        val targetMs = VoiceWaveformExtractor.positionMsForFraction(fraction, knownDuration)

        if (activeVoiceAttachmentId == attachment.id && voicePlayer.activeFilePath() == file.absolutePath) {
            val sought = voicePlayer.seekTo(targetMs)
            if (sought) {
                voicePositionMs = targetMs
            }
        } else {
            val prepared = voicePlayer.prepareAndSeek(
                file = file,
                positionMs = targetMs,
                autoPlay = false,
            ) {
                handleVoiceCompletion(attachment.id)
            }
            if (prepared) {
                val playerDuration = voicePlayer.durationMs().toLong()
                val effectiveDuration = maxOf(attachment.durationMillis ?: 0L, playerDuration).coerceAtLeast(0L)
                activeVoiceAttachmentId = attachment.id
                voiceDurationMs = effectiveDuration
                val clampedTarget = VoiceWaveformExtractor.positionMsForFraction(fraction, effectiveDuration)
                if (clampedTarget != targetMs) {
                    voicePlayer.seekTo(clampedTarget)
                }
                voicePositionMs = clampedTarget
                isVoicePlaying = false
                isVoicePaused = true
            } else {
                haptics.warning()
                onError(voicePlaybackError)
            }
        }
    }

    fun handleVoiceCycleSpeed() {
        if (isLocked) return
        val nextSpeed = nextVoicePlaybackSpeed(voicePlaybackSpeed)
        if (voicePlayer.setPlaybackSpeed(nextSpeed)) {
            haptics.tick()
            voicePlaybackSpeed = nextSpeed
        }
    }

    fun handleAttachmentClick(attachment: NoteAttachment) {
        if (isLocked) return
        if (attachment.kind == AttachmentKind.VOICE) {
            handleVoicePlayPause(attachment)
            return
        }

        val normalizedPath = attachment.relativePath.trim().removePrefix(ATTACHMENT_VOICE_PREFIX)
        val shouldRouteToArca = openAttachmentsOnlyInArca && (
            attachment.kind == AttachmentKind.IMAGE ||
                onPreviewAttachment == null
            )
        if (shouldRouteToArca) {
            val uri = NoteAttachmentHelper.getShareableUri(context, normalizedPath)
            if (uri == null) {
                haptics.warning()
                onError(attachmentOpenError)
                return
            }
            val displayName = normalizedPath.substringAfterLast('/').takeIf { it.isNotBlank() }
            when (ArcaSafeOpener.openInArca(context, uri, attachment.mimeType, displayName)) {
                ArcaOpenResult.Opened -> haptics.tick()
                ArcaOpenResult.ArcaNotInstalled -> {
                    haptics.warning()
                    arcaBlockDialogReasonName = ArcaBlockDialogReason.NOT_INSTALLED.name
                }
                ArcaOpenResult.ArcaSignatureUntrusted -> {
                    haptics.warning()
                    arcaBlockDialogReasonName = ArcaBlockDialogReason.UNTRUSTED_SIGNATURE.name
                }
                ArcaOpenResult.InvalidUri,
                ArcaOpenResult.LaunchFailed -> {
                    haptics.warning()
                    onError(attachmentOpenError)
                }
            }
            return
        }

        if (onPreviewAttachment != null) {
            haptics.tick()
            onPreviewAttachment(attachment)
            return
        }

        val uri = NoteAttachmentHelper.getShareableUri(context, normalizedPath)
        if (uri == null) {
            onError(attachmentOpenError)
            return
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = attachment.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(shareAttachmentTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(sendIntent, shareAttachmentTitle))
        }.onFailure {
            onError(attachmentOpenError)
        }
    }

    val autocompleteTrigger = remember(bodyField.text, bodyField.selection.start, bodyField.selection.collapsed) {
        if (bodyField.selection.collapsed) {
            EditorAutocompleteDetector.detectTrigger(bodyField.text, bodyField.selection.start)
        } else {
            null
        }
    }

    fun handleLinkToolbarClick() {
        val hasSelection = !bodyField.selection.collapsed
        val excludedId = if (hasExistingNote) persistedNoteId else -1L
        val linkCandidates = allNotes.filter { note ->
            !note.isTrashed && note.title.isNotBlank() && note.id != excludedId
        }
        if (hasSelection || linkCandidates.isEmpty()) {
            applyWrap("[[", "]]")
        } else {
            showLinkDialog = true
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = editorBackground,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            EditorTopBar(
                isPreviewMode = isPreviewMode,
                isPinned = isPinned,
                isLocked = isLocked,
                isArchived = isArchived,
                hasExistingNote = hasExistingNote,
                canSave = (hasNoteContent || isDirty) && (!isLocked || hasExistingNote),
                showOverflowMenu = showOverflowMenu,
                onBack = ::handleBack,
                onToggleMode = { preview ->
                    if (isPreviewMode != preview) {
                        haptics.tick()
                        if (preview) {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }
                        isPreviewMode = preview
                    }
                },
                onSave = ::handleManualSave,
                onTogglePin = ::handleTogglePin,
                onLockClick = {
                    if (hasExistingNote) {
                        haptics.tick()
                        lockDialogModeName = if (isLocked) {
                            LockDialogMode.UNLOCK_REMOVE.name
                        } else {
                            LockDialogMode.LOCK.name
                        }
                    }
                },
                onOverflowExpandedChange = { showOverflowMenu = it },
                onHistoryClick = {
                    showOverflowMenu = false
                    requireSavedNoteOrHint { showRevisionsSheet = true }
                },
                onBacklinksClick = {
                    showOverflowMenu = false
                    requireSavedNoteOrHint {
                        saveDirtyBeforeLeave(createRevision = false)
                        onOpenBacklinks()
                    }
                },
                onExportClick = { format ->
                    showOverflowMenu = false
                    saveDirtyBeforeLeave(createRevision = false)
                    onExportNote(format)
                },
                onCreateCalendarEventClick = {
                    showOverflowMenu = false
                    haptics.tick()
                    onCreateCalendarEvent(title.trim())
                },
                onSendViaMessagesClick = {
                    showOverflowMenu = false
                    haptics.tick()
                    onSendViaMessages(title.trim(), bodyText)
                },
                onOpenOrCreateContactClick = {
                    showOverflowMenu = false
                    haptics.tick()
                    onOpenOrCreateContact(title.trim(), bodyText, visibleTags)
                },
                onOpenFilesClick = {
                    showOverflowMenu = false
                    haptics.tick()
                    onOpenFiles()
                },
                onArchiveClick = {
                    showOverflowMenu = false
                    if (hasExistingNote) {
                        haptics.tick()
                        saveDirtyBeforeLeave(
                            createRevision = false,
                            archivedOverride = !isArchived,
                        )
                        // Pass un-flipped state so caller performs the matching archive/unarchive action.
                        onArchive(buildCurrentNote(archivedOverride = isArchived))
                    }
                },
                onTrashClick = {
                    showOverflowMenu = false
                    if (hasExistingNote) {
                        haptics.warning()
                        showTrashDialog = true
                    }
                },
            )

            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )

            val activeScrollState = if (isPreviewMode) previewScrollState else editScrollState
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(activeScrollState)
                    .padding(horizontal = PharosSpacing.screenHorizontal)
            ) {
                Spacer(modifier = Modifier.height(PharosSpacing.sm))

                EditorTitleField(
                    value = title,
                    onValueChange = { title = it },
                    readOnly = isPreviewMode,
                    isLocked = isLocked,
                )

                Spacer(modifier = Modifier.height(PharosSpacing.xs))

                EditorMetadataStrip(
                    notebookName = selectedNotebook?.name
                        ?: stringResource(R.string.notes_editor_notebook_fallback),
                    notebookColorArgb = selectedNotebook?.colorArgb ?: 0,
                    colorArgb = colorArgb,
                    tags = visibleTags,
                    tagColors = linkColorState.tagColors,
                    isLocked = isLocked,
                    onNotebookClick = { if (notebooks.isNotEmpty()) showNotebookDialog = true },
                    onColorClick = { showColorDialog = true },
                    onAddTagClick = { if (!isLocked) showAddTagDialog = true },
                    onRemoveTag = { tagToRemove ->
                        if (!isLocked) {
                            haptics.tick()
                            tags = tags.filterNot { it == tagToRemove }
                        }
                    }
                )

                val voiceAttachments = remember(attachments) {
                    attachments.filter { it.kind == AttachmentKind.VOICE }
                }
                val otherAttachments = remember(attachments) {
                    attachments.filter { it.kind != AttachmentKind.VOICE }
                }
                if (otherAttachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                    EditorAttachmentStrip(
                        attachments = otherAttachments,
                        onAttachmentClick = ::handleAttachmentClick,
                        onRequestDelete = { attachment ->
                            haptics.warning()
                            pendingDeleteAttachmentId = attachment.id
                        },
                    )
                }
                if (voiceAttachments.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    ) {
                        voiceAttachments.forEach { voiceAttachment ->
                            key(voiceAttachment.id, voiceAttachment.relativePath) {
                                val fallbackBars = remember(voiceAttachment.relativePath, voiceAttachment.sizeBytes) {
                                    VoiceWaveformExtractor.fallbackEnvelope(
                                        seed = "${voiceAttachment.relativePath}:${voiceAttachment.sizeBytes}",
                                        barCount = DEFAULT_WAVEFORM_BAR_COUNT,
                                    )
                                }
                                var waveformBars by remember(voiceAttachment.relativePath) {
                                    mutableStateOf(fallbackBars)
                                }
                                LaunchedEffect(voiceAttachment.relativePath) {
                                    val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(
                                        context,
                                        voiceAttachment.relativePath,
                                    )
                                    if (file != null && file.isFile) {
                                        waveformBars = VoiceWaveformExtractor.extractWaveform(
                                            file = file,
                                            barCount = DEFAULT_WAVEFORM_BAR_COUNT,
                                        )
                                    }
                                }
                                val isCardActive = activeVoiceAttachmentId == voiceAttachment.id
                                val cardDurationMs = if (isCardActive) {
                                    maxOf(voiceAttachment.durationMillis ?: 0L, voiceDurationMs)
                                } else {
                                    voiceAttachment.durationMillis ?: 0L
                                }
                                VoiceMemoPlayerCard(
                                    attachment = voiceAttachment,
                                    waveformBars = waveformBars,
                                    isActive = isCardActive,
                                    isPlaying = isCardActive && isVoicePlaying,
                                    positionMs = if (isCardActive) voicePositionMs else 0,
                                    durationMs = cardDurationMs,
                                    playbackSpeed = voicePlaybackSpeed,
                                    enabled = !isLocked,
                                    onPlayPause = { handleVoicePlayPause(voiceAttachment) },
                                    onSeekFraction = { fraction -> handleVoiceSeek(voiceAttachment, fraction) },
                                    onCycleSpeed = ::handleVoiceCycleSpeed,
                                    onRequestDelete = {
                                        if (!isLocked) {
                                            haptics.warning()
                                            pendingDeleteAttachmentId = voiceAttachment.id
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(PharosSpacing.md))

                if (isPreviewMode) {
                    MarkdownPreviewContent(
                        blocks = parsedBlocks,
                        resolveWikilinkColor = wikilinkColorResolver,
                        resolveTagColor = tagColorResolver,
                        onToggleChecklist = { lineIndex ->
                            val currentField = bodyField
                            val updated = MarkdownBlockParser.toggleChecklistAtLine(currentField.text, lineIndex)
                            if (updated != currentField.text) {
                                haptics.tick()
                                val safeStart = currentField.selection.start.coerceIn(0, updated.length)
                                val safeEnd = currentField.selection.end.coerceIn(0, updated.length)
                                updateBodyField(
                                    TextFieldValue(
                                        text = updated,
                                        selection = TextRange(safeStart, safeEnd)
                                    )
                                )
                            }
                        },
                        onWikilinkClick = { targetTitle ->
                            haptics.tick()
                            saveDirtyBeforeLeave(createRevision = false)
                            onNavigateToWikilink(targetTitle)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = PharosSpacing.xxl)
                    )
                } else {
                    EditorBodyField(
                        value = bodyField,
                        onValueChange = { updateBodyField(it) },
                        isLocked = isLocked,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 360.dp)
                            .padding(bottom = PharosSpacing.xxl)
                    )
                }
            }

            AnimatedVisibility(
                visible = !isPreviewMode,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    EditorAutocompleteBar(
                        trigger = if (isLocked) null else autocompleteTrigger,
                        allNotes = allNotes,
                        allTags = allTags,
                        currentNoteId = if (hasExistingNote) persistedNoteId else -1L,
                        onSelectSuggestion = { suggestion ->
                            val trigger = autocompleteTrigger ?: return@EditorAutocompleteBar
                            val (updatedText, newCursor) = EditorAutocompleteDetector.applySuggestion(
                                text = bodyField.text,
                                cursor = bodyField.selection.start,
                                trigger = trigger,
                                value = suggestion,
                            )
                            val safeCursor = newCursor.coerceIn(0, updatedText.length)
                            updateBodyField(
                                TextFieldValue(
                                    text = updatedText,
                                    selection = TextRange(safeCursor),
                                )
                            )
                        },
                    )
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline
                    )
                    MarkdownFormattingToolbar(
                        canUndo = undoStack.isNotEmpty(),
                        canRedo = redoStack.isNotEmpty(),
                        onUndo = ::performUndo,
                        onRedo = ::performRedo,
                        onHeading1 = { haptics.tick(); applyLinePrefix("# ") },
                        onHeading2 = { haptics.tick(); applyLinePrefix("## ") },
                        onHeading3 = { haptics.tick(); applyLinePrefix("### ") },
                        onBold = { haptics.tick(); applyWrap("**", "**") },
                        onItalic = { haptics.tick(); applyWrap("*", "*") },
                        onStrike = { haptics.tick(); applyWrap("~~", "~~") },
                        onInlineCode = { haptics.tick(); applyWrap("`", "`") },
                        onCodeBlock = { haptics.tick(); applyWrap("```\n", "\n```") },
                        onChecklist = { haptics.tick(); applyLinePrefix("- [ ] ") },
                        onBullet = { haptics.tick(); applyLinePrefix("- ") },
                        onNumbered = { haptics.tick(); applyLinePrefix("1. ") },
                        onQuote = { haptics.tick(); applyLinePrefix("> ") },
                        onCallout = { haptics.tick(); applyLinePrefix("> [!NOTE] ") },
                        onDivider = { haptics.tick(); applyDivider() },
                        onLink = { haptics.tick(); handleLinkToolbarClick() },
                        onTable = { haptics.tick(); showTableSheet = true },
                        onPhoto = { requireSavedNoteOrHint(onPickPhoto) },
                        onSketch = { requireSavedNoteOrHint { showSketchSheet = true } },
                        onVoice = {
                            requireSavedNoteOrHint {
                                if (!isLocked) {
                                    stopVoicePlayback()
                                    if (!voiceRecordingLegalConsentAcknowledged) {
                                        showVoiceLegalDialog = true
                                    } else {
                                        showVoiceSheet = true
                                    }
                                }
                            }
                        },
                        cheatSheetDesc = markdownCheatSheetDesc,
                        onOpenMarkdownCheatSheet = {
                            haptics.tick()
                            onOpenMarkdownCheatSheet()
                        },
                        containerColor = editorBackground,
                    )
                }
            }

            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )

            EditorStatusFooter(
                wordCount = wordCount,
                readingMinutes = readingMinutes,
                checklistChecked = checklistStats.checked,
                checklistTotal = checklistStats.total,
                isDirty = isDirty,
                hasSavedNote = hasExistingNote,
                containerColor = editorBackground
            )
        }
    }

    if (showNotebookDialog) {
        NotebookPickerDialog(
            notebooks = notebooks,
            selectedId = selectedNotebookId,
            onSelect = { notebookId ->
                haptics.tick()
                selectedNotebookId = notebookId
                showNotebookDialog = false
            },
            onDismiss = { showNotebookDialog = false }
        )
    }

    if (showColorDialog) {
        NoteColorPickerDialog(
            selectedColorArgb = colorArgb,
            onSelect = { nextColor ->
                haptics.tick()
                colorArgb = nextColor
                showColorDialog = false
            },
            onDismiss = { showColorDialog = false }
        )
    }

    if (showAddTagDialog && !isLocked) {
        AddTagDialog(
            onAdd = { raw ->
                val normalized = raw.trim().removePrefix("#").trim().lowercase(Locale.ROOT)
                if (normalized.isNotEmpty() && normalized !in tags) {
                    haptics.tick()
                    tags = tags + normalized
                }
                showAddTagDialog = false
            },
            onDismiss = { showAddTagDialog = false }
        )
    }

    if (showLinkDialog) {
        val excludedId = if (hasExistingNote) persistedNoteId else -1L
        val candidates = remember(allNotes, excludedId) {
            allNotes.filter { note ->
                !note.isTrashed && note.title.isNotBlank() && note.id != excludedId
            }.sortedByDescending { it.updatedAtMillis }
        }
        WikilinkPickerDialog(
            notes = candidates,
            resolveNoteColor = { candidate ->
                val argb = resolveWikilinkColorArgb(
                    targetTitle = candidate.title,
                    sourceNoteId = persistedNoteId,
                    sourceUid = draftUid,
                    sourceTags = visibleTags,
                    sourceNotebookColor = selectedNotebook?.colorArgb ?: 0,
                    allNotes = allNotes,
                    linkColorState = linkColorState,
                )
                if (argb != 0) Color(argb) else null
            },
            onSelectTitle = { targetTitle ->
                val (updated, range) = MarkdownBlockParser.insertAroundSelection(
                    text = bodyField.text,
                    selStart = bodyField.selection.min,
                    selEnd = bodyField.selection.max,
                    prefix = "[[$targetTitle]]",
                    suffix = ""
                )
                haptics.tick()
                updateBodyField(
                    TextFieldValue(
                        text = updated,
                        selection = TextRange(range.last.coerceIn(0, updated.length))
                    )
                )
                showLinkDialog = false
            },
            onInsertEmpty = {
                haptics.tick()
                applyWrap("[[", "]]")
                showLinkDialog = false
            },
            onDismiss = { showLinkDialog = false }
        )
    }

    if (showTrashDialog && hasExistingNote) {
        AlertDialog(
            onDismissRequest = { showTrashDialog = false },
            title = { Text(text = stringResource(R.string.notes_editor_trash_confirm_title)) },
            text = { Text(text = stringResource(R.string.notes_editor_trash_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.warning()
                        showTrashDialog = false
                        val now = System.currentTimeMillis()
                        saveDirtyBeforeLeave(
                            createRevision = false,
                            trashedOverride = true,
                            trashedAtMillisOverride = now,
                        )
                        onTrash(buildCurrentNote())
                    }
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_trash),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showTrashDialog = false }) {
                    Text(text = stringResource(R.string.notes_editor_cancel))
                }
            }
        )
    }

    val activeLockMode = lockDialogMode
    if (activeLockMode != null && hasExistingNote) {
        NotePassphraseDialog(
            mode = activeLockMode,
            onConfirm = { passphraseChars ->
                haptics.confirm()
                lockDialogModeName = null
                if (activeLockMode == LockDialogMode.LOCK) {
                    onLockNote(persistedNoteId, passphraseChars)
                } else {
                    onUnlockRemoveLock(persistedNoteId, passphraseChars)
                }
            },
            onDismiss = { lockDialogModeName = null }
        )
    }

    if (showTableSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTableSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            MarkdownTableEditorSheetContent(
                onInsertTable = { markdown ->
                    haptics.tick()
                    insertBlockMarkdown(markdown)
                    showTableSheet = false
                },
                onDismiss = { showTableSheet = false },
            )
        }
    }

    if (showSketchSheet && hasExistingNote) {
        ModalBottomSheet(
            onDismissRequest = { showSketchSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            SketchCanvasSheetContent(
                onSaveSketch = { relativePath, sizeBytes ->
                    haptics.confirm()
                    onSaveSketch(relativePath, sizeBytes)
                    showSketchSheet = false
                },
                onDismiss = { showSketchSheet = false },
                onError = onError,
            )
        }
    }

    if (showVoiceLegalDialog && hasExistingNote && !isLocked) {
        VoiceRecordingLegalDisclaimerDialog(
            onAcknowledge = {
                haptics.confirm()
                showVoiceLegalDialog = false
                onAcknowledgeVoiceRecordingLegalConsent()
                showVoiceSheet = true
            },
            onDismiss = {
                haptics.tick()
                showVoiceLegalDialog = false
            },
        )
    }

    if (showVoiceSheet && hasExistingNote && !isLocked) {
        ModalBottomSheet(
            onDismissRequest = { showVoiceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            VoiceMemoSheetContent(
                hasAudioPermission = hasAudioPermission,
                onRequestAudioPermission = onRequestAudioPermission,
                onSaveMemo = { relativePath, sizeBytes, durationMillis ->
                    haptics.confirm()
                    onSaveVoiceMemo(relativePath, sizeBytes, durationMillis)
                    showVoiceSheet = false
                },
                onDismiss = { showVoiceSheet = false },
            )
        }
    }

    if (showRevisionsSheet && hasExistingNote) {
        ModalBottomSheet(
            onDismissRequest = { showRevisionsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            RevisionHistorySheetContent(
                revisions = revisions,
                currentWordCount = wordCount,
                onRestoreRevision = { revision ->
                    haptics.confirm()
                    persistNote(createRevision = true)
                    title = revision.title
                    updateBodyField(
                        TextFieldValue(
                            text = revision.contentMarkdown,
                            selection = TextRange(revision.contentMarkdown.length),
                        )
                    )
                    showRevisionsSheet = false
                },
                onDismiss = { showRevisionsSheet = false },
            )
        }
    }

    pendingDeleteAttachment?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteAttachmentId = null },
            title = { Text(text = stringResource(R.string.notes_editor_attachment_delete_title)) },
            text = { Text(text = stringResource(R.string.notes_editor_attachment_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.warning()
                        if (activeVoiceAttachmentId == target.id) {
                            stopVoicePlayback()
                        }
                        pendingDeleteAttachmentId = null
                        onDeleteAttachment(target)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_attachment_delete),
                        color = PharosTheme.colors.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteAttachmentId = null }) {
                    Text(text = stringResource(R.string.notes_editor_cancel))
                }
            }
        )
    }

    if (arcaBlockDialogReason != null && !isLocked) {
        ArcaRequiredDialog(
            reason = arcaBlockDialogReason,
            onInstall = {
                haptics.tick()
                arcaBlockDialogReasonName = null
                onInstallArcaInSuite()
            },
            onDismiss = {
                haptics.tick()
                arcaBlockDialogReasonName = null
            }
        )
    }
}

@Composable
private fun ArcaRequiredDialog(
    reason: ArcaBlockDialogReason,
    onInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isUntrusted = reason == ArcaBlockDialogReason.UNTRUSTED_SIGNATURE
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = if (isUntrusted) {
            {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = PharosTheme.colors.danger
                )
            }
        } else {
            null
        },
        title = {
            Text(
                text = stringResource(
                    if (isUntrusted) {
                        R.string.notes_arca_dialog_title_untrusted
                    } else {
                        R.string.notes_arca_dialog_title_missing
                    }
                )
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Text(
                text = stringResource(
                    if (isUntrusted) {
                        R.string.notes_arca_dialog_body_untrusted
                    } else {
                        R.string.notes_arca_dialog_body_missing
                    }
                )
            )
        },
        confirmButton = {
            TextButton(onClick = onInstall) {
                Text(
                    text = stringResource(
                        if (isUntrusted) {
                            R.string.notes_arca_dialog_reinstall_cta
                        } else {
                            R.string.notes_arca_dialog_install_cta
                        }
                    ),
                    color = if (isUntrusted) {
                        PharosTheme.colors.danger
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_arca_dialog_dismiss))
            }
        }
    )
}

@Composable
private fun EditorTopBar(
    isPreviewMode: Boolean,
    isPinned: Boolean,
    isLocked: Boolean,
    isArchived: Boolean,
    hasExistingNote: Boolean,
    canSave: Boolean,
    showOverflowMenu: Boolean,
    onBack: () -> Unit,
    onToggleMode: (Boolean) -> Unit,
    onSave: () -> Unit,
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
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TopBarHeight)
            .padding(horizontal = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.notes_editor_back),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        EditorModeTogglePill(
            isPreviewMode = isPreviewMode,
            onToggleMode = onToggleMode
        )

        Spacer(modifier = Modifier.weight(1f))

        IconButton(
            onClick = onSave,
            enabled = canSave,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(R.string.notes_editor_save),
                tint = if (canSave) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                }
            )
        }

        IconButton(
            onClick = onTogglePin,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                contentDescription = stringResource(
                    if (isPinned) R.string.notes_editor_unpin else R.string.notes_editor_pin
                ),
                tint = if (isPinned) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        IconButton(
            onClick = onLockClick,
            enabled = hasExistingNote,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                contentDescription = stringResource(
                    if (isLocked) R.string.notes_editor_unlock else R.string.notes_editor_lock
                ),
                tint = when {
                    !hasExistingNote -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    isLocked -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Box {
            IconButton(
                onClick = { onOverflowExpandedChange(true) },
                enabled = hasExistingNote,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.notes_editor_more),
                    tint = if (hasExistingNote) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    }
                )
            }

            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { onOverflowExpandedChange(false) }
            ) {
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_history))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null
                        )
                    },
                    onClick = onHistoryClick
                )
                if (hasExistingNote && !isLocked) {
                    DropdownMenuItem(
                        text = {
                            Text(text = stringResource(R.string.notes_editor_backlinks_graph))
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Hub,
                                contentDescription = null
                            )
                        },
                        onClick = onBacklinksClick
                    )
                }
                HorizontalDivider(
                    thickness = HairlineWidth,
                    color = PharosTheme.colors.hairline
                )
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_export_md))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null
                        )
                    },
                    onClick = { onExportClick(NoteExportFormat.MARKDOWN) }
                )
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_export_txt))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.TextSnippet,
                            contentDescription = null
                        )
                    },
                    onClick = { onExportClick(NoteExportFormat.PLAIN_TEXT) }
                )
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_export_html))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null
                        )
                    },
                    onClick = { onExportClick(NoteExportFormat.HTML) }
                )
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_export_pdf))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null
                        )
                    },
                    onClick = { onExportClick(NoteExportFormat.PDF) }
                )
                HorizontalDivider(
                    thickness = HairlineWidth,
                    color = PharosTheme.colors.hairline
                )
                if (!isLocked) {
                    DropdownMenuItem(
                        text = {
                            Text(text = stringResource(R.string.notes_editor_create_calendar_event))
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Event,
                                contentDescription = null
                            )
                        },
                        onClick = onCreateCalendarEventClick
                    )
                    DropdownMenuItem(
                        text = {
                            Text(text = stringResource(R.string.notes_editor_send_message))
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Sms,
                                contentDescription = null
                            )
                        },
                        onClick = onSendViaMessagesClick
                    )
                    DropdownMenuItem(
                        text = {
                            Text(text = stringResource(R.string.notes_editor_open_contact))
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PersonAdd,
                                contentDescription = null
                            )
                        },
                        onClick = onOpenOrCreateContactClick
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(R.string.notes_editor_open_files))
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null
                        )
                    },
                    onClick = onOpenFilesClick
                )
                HorizontalDivider(
                    thickness = HairlineWidth,
                    color = PharosTheme.colors.hairline
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(
                                if (isArchived) R.string.notes_editor_unarchive else R.string.notes_editor_archive
                            )
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                            contentDescription = null
                        )
                    },
                    onClick = onArchiveClick
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.notes_editor_trash),
                            color = PharosTheme.colors.danger
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = PharosTheme.colors.danger
                        )
                    },
                    onClick = onTrashClick
                )
            }
        }
    }
}

@Composable
private fun EditorModeTogglePill(
    isPreviewMode: Boolean,
    onToggleMode: (Boolean) -> Unit
) {
    val editDesc = stringResource(R.string.notes_editor_mode_edit)
    val previewDesc = stringResource(R.string.notes_editor_mode_preview)

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(PharosTheme.colors.surfaceSubtle)
            .border(HairlineWidth, PharosTheme.colors.hairline, RoundedCornerShape(PharosCornerRadius.pill))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ModePillSegment(
            selected = !isPreviewMode,
            icon = Icons.Rounded.Edit,
            contentDesc = editDesc,
            onClick = { onToggleMode(false) }
        )
        ModePillSegment(
            selected = isPreviewMode,
            icon = Icons.Rounded.Visibility,
            contentDesc = previewDesc,
            onClick = { onToggleMode(true) }
        )
    }
}

@Composable
private fun ModePillSegment(
    selected: Boolean,
    icon: ImageVector,
    contentDesc: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 30.dp)
                .clip(RoundedCornerShape(PharosCornerRadius.pill))
                .background(if (selected) PharosTheme.colors.accentSoft else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun EditorTitleField(
    value: String,
    onValueChange: (String) -> Unit,
    readOnly: Boolean,
    isLocked: Boolean = false,
) {
    val placeholder = stringResource(R.string.notes_editor_title_placeholder)
    val style = MaterialTheme.typography.headlineSmall.copy(
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    )
    val keyboardOptions = remember(isLocked) {
        if (isLocked) {
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
            )
        } else {
            KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
        }
    }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        readOnly = readOnly,
        textStyle = style,
        keyboardOptions = keyboardOptions,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        singleLine = false,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.fillMaxWidth()) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = style,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
private fun EditorMetadataStrip(
    notebookName: String,
    notebookColorArgb: Int,
    colorArgb: Int,
    tags: List<String>,
    tagColors: Map<String, Int> = emptyMap(),
    isLocked: Boolean = false,
    onNotebookClick: () -> Unit,
    onColorClick: () -> Unit,
    onAddTagClick: () -> Unit,
    onRemoveTag: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        // Notebook selector chip
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .clickable(role = Role.Button, onClick = onNotebookClick),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = PharosTheme.colors.surfaceSubtle,
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (notebookColorArgb != 0) Color(notebookColorArgb)
                                else MaterialTheme.colorScheme.primary
                            )
                    )
                    Text(
                        text = notebookName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // Color dot picker trigger
        val colorDesc = stringResource(R.string.notes_editor_color_label)
        Box(
            modifier = Modifier
                .size(PharosSpacing.minTouchTarget)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onColorClick)
                .semantics { contentDescription = colorDesc },
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = CircleShape,
                color = PharosTheme.colors.surfaceSubtle,
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (colorArgb != 0) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(colorArgb))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), CircleShape)
                        )
                    }
                }
            }
        }

        if (isLocked) {
            // Honest privacy indicator: tags are not stored or shown in plaintext on locked notes.
            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = PharosTheme.colors.accentSoft.copy(alpha = 0.72f),
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 32.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = stringResource(R.string.notes_list_encrypted_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        } else {
            // Editable tags
            tags.forEach { tag ->
                val removeDesc = stringResource(R.string.notes_editor_remove_tag, tag)
                val resolvedTagArgb = tagColors[normalizeLinkTag(tag)] ?: 0
                val tagTint = if (resolvedTagArgb != 0) Color(resolvedTagArgb) else PharosTheme.colors.accentInk
                val tagBg = if (resolvedTagArgb != 0) {
                    tagTint.copy(alpha = 0.14f)
                } else {
                    PharosTheme.colors.accentSoft.copy(alpha = 0.72f)
                }
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = tagBg,
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .padding(start = 10.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (resolvedTagArgb != 0) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(tagTint)
                            )
                        }
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelMedium,
                            color = tagTint,
                            maxLines = 1,
                            softWrap = false
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 36.dp, minHeight = PharosSpacing.minTouchTarget)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = { onRemoveTag(tag) })
                                .semantics { contentDescription = removeDesc },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = tagTint.copy(alpha = 0.8f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }

            // Add tag trigger
            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(role = Role.Button, onClick = onAddTagClick),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = Color.Transparent,
                    border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.notes_editor_add_tag),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorBodyField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    isLocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    val placeholder = stringResource(R.string.notes_editor_body_placeholder)
    val style = MaterialTheme.typography.bodyLarge.copy(
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = BodyEditorialLineHeight
    )
    val keyboardOptions = remember(isLocked) {
        if (isLocked) {
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
            )
        } else {
            KeyboardOptions.Default
        }
    }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style,
        keyboardOptions = keyboardOptions,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier,
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.fillMaxWidth()) {
                if (value.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = style,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    )
                }
                innerTextField()
            }
        }
    )
}

@Composable
private fun EditorAttachmentStrip(
    attachments: List<NoteAttachment>,
    onAttachmentClick: (NoteAttachment) -> Unit,
    onRequestDelete: (NoteAttachment) -> Unit,
) {
    val context = LocalContext.current
    val stripLabel = stringResource(R.string.notes_editor_attachments_label)
    val deleteDesc = stringResource(R.string.notes_editor_attachment_delete)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .semantics { contentDescription = stripLabel },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        attachments.forEach { attachment ->
            val fileName = remember(attachment.relativePath) {
                attachment.relativePath.substringAfterLast('/')
            }
            val sizeLabel = remember(context, attachment.sizeBytes) {
                Formatter.formatShortFileSize(context, attachment.sizeBytes)
            }
            val leadingIcon = when (attachment.kind) {
                AttachmentKind.IMAGE -> Icons.Rounded.Image
                AttachmentKind.SKETCH -> Icons.Rounded.Brush
                AttachmentKind.VOICE -> Icons.Rounded.PlayArrow
            }

            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.control),
                color = PharosTheme.colors.surfaceSubtle,
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                modifier = Modifier
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .clickable(role = Role.Button, onClick = { onAttachmentClick(attachment) })
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .padding(start = PharosSpacing.xs, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.widthIn(max = 180.dp)) {
                        Text(
                            text = fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = sizeLabel,
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget,
                            )
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = { onRequestDelete(attachment) })
                            .semantics { contentDescription = deleteDesc },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownFormattingToolbar(
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onHeading1: () -> Unit,
    onHeading2: () -> Unit,
    onHeading3: () -> Unit,
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onStrike: () -> Unit,
    onInlineCode: () -> Unit,
    onCodeBlock: () -> Unit,
    onChecklist: () -> Unit,
    onBullet: () -> Unit,
    onNumbered: () -> Unit,
    onQuote: () -> Unit,
    onCallout: () -> Unit,
    onDivider: () -> Unit,
    onLink: () -> Unit,
    onTable: () -> Unit,
    onPhoto: () -> Unit,
    onSketch: () -> Unit,
    onVoice: () -> Unit,
    cheatSheetDesc: String,
    onOpenMarkdownCheatSheet: () -> Unit,
    containerColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ToolbarHeight)
            .background(containerColor)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        ToolbarIconAction(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.notes_editor_undo), onUndo, enabled = canUndo)
        ToolbarIconAction(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.notes_editor_redo), onRedo, enabled = canRedo)
        ToolbarVerticalRule()
        ToolbarTextAction("H1", stringResource(R.string.notes_editor_fmt_h1), onHeading1)
        ToolbarTextAction("H2", stringResource(R.string.notes_editor_fmt_h2), onHeading2)
        ToolbarTextAction("H3", stringResource(R.string.notes_editor_fmt_h3), onHeading3)
        ToolbarVerticalRule()
        ToolbarIconAction(Icons.Rounded.FormatBold, stringResource(R.string.notes_editor_fmt_bold), onBold)
        ToolbarIconAction(Icons.Rounded.FormatItalic, stringResource(R.string.notes_editor_fmt_italic), onItalic)
        ToolbarIconAction(Icons.Rounded.FormatStrikethrough, stringResource(R.string.notes_editor_fmt_strike), onStrike)
        ToolbarIconAction(Icons.Rounded.Code, stringResource(R.string.notes_editor_fmt_code), onInlineCode)
        ToolbarIconAction(Icons.Rounded.Terminal, stringResource(R.string.notes_editor_fmt_code_block), onCodeBlock)
        ToolbarVerticalRule()
        ToolbarIconAction(Icons.Rounded.CheckBox, stringResource(R.string.notes_editor_fmt_checklist), onChecklist)
        ToolbarIconAction(Icons.AutoMirrored.Rounded.FormatListBulleted, stringResource(R.string.notes_editor_fmt_bullet), onBullet)
        ToolbarIconAction(Icons.Rounded.FormatListNumbered, stringResource(R.string.notes_editor_fmt_numbered), onNumbered)
        ToolbarVerticalRule()
        ToolbarIconAction(Icons.Rounded.FormatQuote, stringResource(R.string.notes_editor_fmt_quote), onQuote)
        ToolbarIconAction(Icons.Rounded.Info, stringResource(R.string.notes_editor_fmt_callout), onCallout)
        ToolbarIconAction(Icons.Rounded.HorizontalRule, stringResource(R.string.notes_editor_fmt_divider), onDivider)
        ToolbarIconAction(Icons.Rounded.Link, stringResource(R.string.notes_editor_fmt_link), onLink)
        ToolbarVerticalRule()
        ToolbarIconAction(Icons.Rounded.TableChart, stringResource(R.string.notes_editor_fmt_table), onTable)
        ToolbarIconAction(Icons.Rounded.Image, stringResource(R.string.notes_editor_fmt_photo), onPhoto)
        ToolbarIconAction(Icons.Rounded.Brush, stringResource(R.string.notes_editor_fmt_sketch), onSketch)
        ToolbarIconAction(Icons.Rounded.Mic, stringResource(R.string.notes_editor_fmt_voice), onVoice)
        ToolbarVerticalRule()
        ToolbarIconAction(Icons.AutoMirrored.Rounded.HelpOutline, cheatSheetDesc, onOpenMarkdownCheatSheet)
    }
}

@Composable
private fun ToolbarTextAction(
    label: String,
    contentDesc: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ToolbarIconAction(
    icon: ImageVector,
    contentDesc: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Box(
        modifier = Modifier
            .size(PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            },
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ToolbarVerticalRule() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(20.dp)
            .background(PharosTheme.colors.hairline)
    )
}

@Composable
private fun EditorStatusFooter(
    wordCount: Int,
    readingMinutes: Int,
    checklistChecked: Int,
    checklistTotal: Int,
    isDirty: Boolean,
    hasSavedNote: Boolean,
    containerColor: Color
) {
    val wordsText = stringResource(R.string.notes_editor_footer_words, wordCount)
    val readText = stringResource(R.string.notes_editor_footer_read_min, readingMinutes)
    val checklistText = if (checklistTotal > 0) {
        stringResource(R.string.notes_editor_footer_checklist, checklistChecked, checklistTotal)
    } else {
        null
    }
    val statusText = when {
        isDirty -> stringResource(R.string.notes_editor_unsaved_status)
        hasSavedNote -> stringResource(R.string.notes_editor_saved_status)
        else -> null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = FooterHeight)
            .background(containerColor)
            .padding(horizontal = PharosSpacing.screenHorizontal),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        FlowRow(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = wordsText,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            if (readingMinutes > 0) {
                Text(
                    text = readText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (checklistText != null) {
                Text(
                    text = checklistText,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = if (checklistChecked == checklistTotal) {
                        PharosTheme.colors.success
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (statusText != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (isDirty) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MarkdownPreviewContent(
    blocks: List<MarkdownBlock>,
    onToggleChecklist: (Int) -> Unit,
    onWikilinkClick: (String) -> Unit,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    modifier: Modifier = Modifier
) {
    if (blocks.isEmpty()) {
        Text(
            text = stringResource(R.string.notes_editor_preview_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = modifier.padding(top = PharosSpacing.xs)
        )
        return
    }

    val linkColor = PharosTheme.colors.accentInk
    val codeBg = PharosTheme.colors.surfaceSubtle
    val codeInk = MaterialTheme.colorScheme.onSurface
    val tagColor = PharosTheme.colors.accentInk
    val currentOnWikilinkClick by rememberUpdatedState(onWikilinkClick)
    val stableWikilinkClick = remember {
        { targetTitle: String -> currentOnWikilinkClick(targetTitle) }
    }
    val currentOnToggleChecklist by rememberUpdatedState(onToggleChecklist)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        blocks.forEach { block ->
            key(block.blockKey()) {
                when (block) {
                    is MarkdownBlock.Heading -> HeadingBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.Paragraph -> Text(
                        text = rememberInlineAnnotatedString(
                            raw = block.text,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            codeInk = codeInk,
                            tagColor = tagColor,
                            resolveWikilinkColor = resolveWikilinkColor,
                            resolveTagColor = resolveTagColor,
                            onWikilinkClick = stableWikilinkClick
                        ),
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BodyEditorialLineHeight),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                    is MarkdownBlock.ChecklistItem -> ChecklistBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onToggle = { currentOnToggleChecklist(block.lineIndex) },
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.BulletItem -> BulletBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.NumberedItem -> NumberedBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.Quote -> QuoteBlockView(
                        text = block.text,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.Callout -> CalloutBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.CodeBlock -> CodeBlockView(block = block)
                    is MarkdownBlock.Table -> TableBlockView(
                        block = block,
                        linkColor = linkColor,
                        codeBg = codeBg,
                        codeInk = codeInk,
                        tagColor = tagColor,
                        resolveWikilinkColor = resolveWikilinkColor,
                        resolveTagColor = resolveTagColor,
                        onWikilinkClick = stableWikilinkClick
                    )
                    is MarkdownBlock.Divider -> HorizontalDivider(
                        modifier = Modifier.padding(vertical = PharosSpacing.xs),
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline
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
private fun HeadingBlockView(
    block: MarkdownBlock.Heading,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topSpace)
    ) {
        Text(
            text = rememberInlineAnnotatedString(
                raw = block.text,
                linkColor = linkColor,
                codeBg = codeBg,
                codeInk = codeInk,
                tagColor = tagColor,
                resolveWikilinkColor = resolveWikilinkColor,
                resolveTagColor = resolveTagColor,
                onWikilinkClick = onWikilinkClick
            ),
            style = style,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (block.level == 1) {
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )
        }
    }
}

@Composable
private fun ChecklistBlockView(
    block: MarkdownBlock.ChecklistItem,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onToggle: () -> Unit,
    onWikilinkClick: (String) -> Unit
) {
    val indent = (block.indentLevel.coerceIn(0, MaxIndentLevel)) * IndentStepDp.value
    val textColor = if (block.checked) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None
    val stateLabel = stringResource(
        if (block.checked) R.string.notes_editor_checklist_checked
        else R.string.notes_editor_checklist_unchecked
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent.dp)
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(vertical = 10.dp, horizontal = 2.dp)
            .semantics { stateDescription = stateLabel },
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = if (block.checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
            contentDescription = null,
            tint = if (block.checked) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = rememberInlineAnnotatedString(
                raw = block.text,
                linkColor = linkColor,
                codeBg = codeBg,
                codeInk = codeInk,
                tagColor = tagColor,
                resolveWikilinkColor = resolveWikilinkColor,
                resolveTagColor = resolveTagColor,
                onWikilinkClick = onWikilinkClick
            ),
            style = MaterialTheme.typography.bodyLarge.copy(
                lineHeight = BodyEditorialLineHeight,
                textDecoration = textDecoration
            ),
            color = textColor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BulletBlockView(
    block: MarkdownBlock.BulletItem,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
    val indent = (block.indentLevel.coerceIn(0, MaxIndentLevel)) * IndentStepDp.value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent.dp + 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 10.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = rememberInlineAnnotatedString(
                raw = block.text,
                linkColor = linkColor,
                codeBg = codeBg,
                codeInk = codeInk,
                tagColor = tagColor,
                resolveWikilinkColor = resolveWikilinkColor,
                resolveTagColor = resolveTagColor,
                onWikilinkClick = onWikilinkClick
            ),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BodyEditorialLineHeight),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun NumberedBlockView(
    block: MarkdownBlock.NumberedItem,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
    val indent = (block.indentLevel.coerceIn(0, MaxIndentLevel)) * IndentStepDp.value
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indent.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "${block.number}.",
            style = PharosTextStyles.tabularNumberBody.copy(
                fontWeight = FontWeight.Medium,
                lineHeight = BodyEditorialLineHeight
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 24.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = rememberInlineAnnotatedString(
                raw = block.text,
                linkColor = linkColor,
                codeBg = codeBg,
                codeInk = codeInk,
                tagColor = tagColor,
                resolveWikilinkColor = resolveWikilinkColor,
                resolveTagColor = resolveTagColor,
                onWikilinkClick = onWikilinkClick
            ),
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = BodyEditorialLineHeight),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QuoteBlockView(
    text: String,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .width(CalloutRailWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outline)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = rememberInlineAnnotatedString(
                raw = text,
                linkColor = linkColor,
                codeBg = codeBg,
                codeInk = codeInk,
                tagColor = tagColor,
                resolveWikilinkColor = resolveWikilinkColor,
                resolveTagColor = resolveTagColor,
                onWikilinkClick = onWikilinkClick
            ),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontStyle = FontStyle.Italic,
                lineHeight = BodyEditorialLineHeight
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CalloutBlockView(
    block: MarkdownBlock.Callout,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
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
    val defaultTitle = when (block.kind) {
        CalloutKind.NOTE -> stringResource(R.string.notes_editor_callout_note)
        CalloutKind.TIP -> stringResource(R.string.notes_editor_callout_tip)
        CalloutKind.WARN -> stringResource(R.string.notes_editor_callout_warn)
    }
    val displayTitle = block.title.takeIf { it.isNotBlank() } ?: defaultTitle

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = containerColor,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(CalloutRailWidth + 1.dp)
                    .fillMaxHeight()
                    .background(railColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = railColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = titleColor
                    )
                }
                if (block.body.isNotBlank()) {
                    Text(
                        text = rememberInlineAnnotatedString(
                            raw = block.body,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            codeInk = codeInk,
                            tagColor = tagColor,
                            resolveWikilinkColor = resolveWikilinkColor,
                            resolveTagColor = resolveTagColor,
                            onWikilinkClick = onWikilinkClick
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockView(block: MarkdownBlock.CodeBlock) {
    val label = block.language.ifBlank { stringResource(R.string.notes_editor_code_fallback_label) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(PharosSpacing.sm)
            ) {
                Text(
                    text = block.code,
                    style = PharosTextStyles.monoCode,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun TableBlockView(
    block: MarkdownBlock.Table,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Row(
                modifier = Modifier
                    .height(IntrinsicSize.Min)
                    .background(PharosTheme.colors.surfaceSubtle),
                verticalAlignment = Alignment.CenterVertically
            ) {
                block.headers.forEachIndexed { colIndex, header ->
                    Text(
                        text = rememberInlineAnnotatedString(
                            raw = header,
                            linkColor = linkColor,
                            codeBg = codeBg,
                            codeInk = codeInk,
                            tagColor = tagColor,
                            resolveWikilinkColor = resolveWikilinkColor,
                            resolveTagColor = resolveTagColor,
                            onWikilinkClick = onWikilinkClick
                        ),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .widthIn(min = TableCellMinWidth, max = TableCellMaxWidth)
                            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
                    )
                    if (colIndex < block.headers.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(HairlineWidth)
                                .fillMaxHeight()
                                .background(PharosTheme.colors.hairline)
                        )
                    }
                }
            }

            block.rows.forEach { row ->
                HorizontalDivider(
                    thickness = HairlineWidth,
                    color = PharosTheme.colors.hairline
                )
                Row(
                    modifier = Modifier.height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.Top
                ) {
                    block.headers.indices.forEach { colIndex ->
                        val cell = row.getOrNull(colIndex).orEmpty()
                        Text(
                            text = rememberInlineAnnotatedString(
                                raw = cell,
                                linkColor = linkColor,
                                codeBg = codeBg,
                                codeInk = codeInk,
                                tagColor = tagColor,
                                resolveWikilinkColor = resolveWikilinkColor,
                                resolveTagColor = resolveTagColor,
                                onWikilinkClick = onWikilinkClick
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .widthIn(min = TableCellMinWidth, max = TableCellMaxWidth)
                                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
                        )
                        if (colIndex < block.headers.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .width(HairlineWidth)
                                    .fillMaxHeight()
                                    .background(PharosTheme.colors.hairline)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberInlineAnnotatedString(
    raw: String,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
): AnnotatedString = remember(
    raw,
    linkColor,
    codeBg,
    codeInk,
    tagColor,
    resolveWikilinkColor,
    resolveTagColor,
    onWikilinkClick,
) {
    buildInlineMarkdownAnnotatedString(
        raw = raw,
        linkColor = linkColor,
        codeBg = codeBg,
        codeInk = codeInk,
        tagColor = tagColor,
        resolveWikilinkColor = resolveWikilinkColor,
        resolveTagColor = resolveTagColor,
        onWikilinkClick = onWikilinkClick
    )
}

private fun buildInlineMarkdownAnnotatedString(
    raw: String,
    linkColor: Color,
    codeBg: Color,
    codeInk: Color,
    tagColor: Color,
    resolveWikilinkColor: ((String) -> Color)? = null,
    resolveTagColor: ((String) -> Color)? = null,
    onWikilinkClick: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    var i = 0
    val len = raw.length

    while (i < len) {
        val ch = raw[i]

        // Backslash escape
        if (ch == '\\' && i + 1 < len) {
            append(raw[i + 1])
            i += 2
            continue
        }

        // Wikilink [[target]] or [[target|alias]]
        if (ch == '[' && i + 1 < len && raw[i + 1] == '[') {
            val closeIdx = raw.indexOf("]]", startIndex = i + 2)
            if (closeIdx > i + 2) {
                val inner = raw.substring(i + 2, closeIdx)
                if (!inner.contains('\n') && !inner.contains('\r')) {
                    val pipeIdx = inner.indexOf('|')
                    val target = if (pipeIdx >= 0) inner.substring(0, pipeIdx).trim() else inner.trim()
                    val label = if (pipeIdx >= 0) {
                        inner.substring(pipeIdx + 1).trim().ifEmpty { target }
                    } else {
                        target
                    }
                    if (target.isNotEmpty()) {
                        val effectiveLinkColor = resolveWikilinkColor?.invoke(target) ?: linkColor
                        val link = LinkAnnotation.Clickable(
                            tag = "wikilink:$target",
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = effectiveLinkColor,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = TextDecoration.Underline
                                )
                            ),
                            linkInteractionListener = { onWikilinkClick(target) }
                        )
                        withLink(link) {
                            append(label)
                        }
                        i = closeIdx + 2
                        continue
                    }
                }
            }
        }

        // Inline code `...`
        if (ch == '`') {
            val closeIdx = raw.indexOf('`', startIndex = i + 1)
            if (closeIdx > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 0.9.em,
                        color = codeInk,
                        background = codeBg
                    )
                ) {
                    append(raw.substring(i + 1, closeIdx))
                }
                i = closeIdx + 1
                continue
            }
        }

        // Bold **...**
        if (ch == '*' && i + 1 < len && raw[i + 1] == '*') {
            val closeIdx = raw.indexOf("**", startIndex = i + 2)
            if (closeIdx > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                    append(raw.substring(i + 2, closeIdx))
                }
                i = closeIdx + 2
                continue
            }
        }

        // Strikethrough ~~...~~
        if (ch == '~' && i + 1 < len && raw[i + 1] == '~') {
            val closeIdx = raw.indexOf("~~", startIndex = i + 2)
            if (closeIdx > i + 2) {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(raw.substring(i + 2, closeIdx))
                }
                i = closeIdx + 2
                continue
            }
        }

        // Italic *...*
        if (ch == '*') {
            val closeIdx = raw.indexOf('*', startIndex = i + 1)
            if (closeIdx > i + 1 && raw[i + 1] != ' ') {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(raw.substring(i + 1, closeIdx))
                }
                i = closeIdx + 1
                continue
            }
        }

        // Inline #tag
        if (ch == '#' && (i == 0 || isInlineTagBoundary(raw[i - 1]))) {
            val tagEnd = scanInlineTagEnd(raw, i + 1)
            if (tagEnd > i + 1) {
                val candidate = raw.substring(i + 1, tagEnd).trimEnd('/', '-')
                if (candidate.isNotEmpty() && !InlineHexColorRegex.matches(candidate)) {
                    val effectiveTagColor = resolveTagColor?.invoke(candidate) ?: tagColor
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

private fun isInlineTagBoundary(ch: Char): Boolean =
    ch.isWhitespace() || ch == '(' || ch == '[' || ch == '{' || ch == ',' || ch == ';' || ch == ':'

private fun scanInlineTagEnd(text: String, start: Int): Int {
    if (start >= text.length || !text[start].isLetter()) return start
    var end = start + 1
    while (end < text.length) {
        val c = text[end]
        if (c.isLetterOrDigit() || c == '_' || c == '/' || c == '-') {
            end += 1
        } else {
            break
        }
    }
    return end
}

@Composable
private fun NotebookPickerDialog(
    notebooks: List<Notebook>,
    selectedId: Long,
    onSelect: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_editor_notebook_picker_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                notebooks.forEach { notebook ->
                    val isSelected = notebook.id == selectedId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .clickable(role = Role.RadioButton, onClick = { onSelect(notebook.id) })
                            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(
                                    if (notebook.colorArgb != 0) Color(notebook.colorArgb)
                                    else MaterialTheme.colorScheme.primary
                                )
                        )
                        Text(
                            text = notebook.name,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_editor_cancel))
            }
        }
    )
}

@Composable
private fun NoteColorPickerDialog(
    selectedColorArgb: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_editor_color_label)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                NoteTintOptions.forEach { option ->
                    val isSelected = option.colorArgb == selectedColorArgb
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .clickable(role = Role.RadioButton, onClick = { onSelect(option.colorArgb) })
                            .padding(horizontal = PharosSpacing.xs, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                    ) {
                        if (option.colorArgb == 0) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = 1.5.dp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        shape = CircleShape
                                    )
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(option.colorArgb))
                            )
                        }
                        Text(
                            text = stringResource(option.labelRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_editor_cancel))
            }
        }
    )
}

@Composable
private fun AddTagDialog(
    onAdd: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.notes_editor_add_tag_title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Tag,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                placeholder = { Text(text = stringResource(R.string.notes_editor_tag_placeholder)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (input.isNotBlank()) onAdd(input)
                }),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(input) },
                enabled = input.trim().removePrefix("#").isNotBlank()
            ) {
                Text(text = stringResource(R.string.notes_editor_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_editor_cancel))
            }
        }
    )
}

@Composable
private fun WikilinkPickerDialog(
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
        title = { Text(text = stringResource(R.string.notes_editor_link_picker_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(text = stringResource(R.string.notes_editor_link_search_placeholder)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            text = stringResource(R.string.notes_editor_link_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = PharosSpacing.sm)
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
                                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = resolveNoteColor(note) ?: MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = note.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onInsertEmpty) {
                Text(text = stringResource(R.string.notes_editor_link_insert_empty))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_editor_cancel))
            }
        }
    )
}

@Composable
private fun NotePassphraseDialog(
    mode: LockDialogMode,
    onConfirm: (CharArray) -> Unit,
    onDismiss: () -> Unit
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
            Text(
                text = stringResource(
                    if (isLocking) R.string.notes_editor_lock_title else R.string.notes_editor_unlock_title
                )
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = if (isLocking) {
                        stringResource(R.string.notes_editor_lock_desc, minLen)
                    } else {
                        stringResource(R.string.notes_editor_unlock_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val visual = if (showSecret) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                }
                val toggleDesc = stringResource(
                    if (showSecret) R.string.notes_editor_passphrase_hide
                    else R.string.notes_editor_passphrase_show
                )

                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.notes_editor_passphrase_label)) },
                    visualTransformation = visual,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = if (isLocking) ImeAction.Next else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { if (!isLocking) submitIfValid() }
                    ),
                    isError = tooShort,
                    supportingText = if (tooShort) {
                        { Text(text = stringResource(R.string.notes_editor_passphrase_too_short, minLen)) }
                    } else null,
                    trailingIcon = {
                        IconButton(
                            onClick = { showSecret = !showSecret },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = toggleDesc
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (isLocking) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        singleLine = true,
                        label = { Text(text = stringResource(R.string.notes_editor_passphrase_confirm_label)) },
                        visualTransformation = visual,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { submitIfValid() }
                        ),
                        isError = mismatch,
                        supportingText = if (mismatch) {
                            { Text(text = stringResource(R.string.notes_editor_passphrase_mismatch)) }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSubmit,
                onClick = ::submitIfValid
            ) {
                Text(
                    text = stringResource(
                        if (isLocking) R.string.notes_editor_lock_confirm else R.string.notes_editor_unlock_confirm
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = ::clearAndDismiss) {
                Text(text = stringResource(R.string.notes_editor_cancel))
            }
        }
    )
}
