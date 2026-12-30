package team.pharos.notes.ui

import android.content.ClipData
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.IdempotentActionGuard
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.ArcaInstallStatus
import team.pharos.interop.ArcaOpenResult
import team.pharos.interop.ArcaSafeOpener
import team.pharos.notes.R
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.ChecklistStats
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.NotePaperStyle
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.core.moveChecklistLine
import team.pharos.notes.core.normalizeLinkTag
import team.pharos.notes.core.resolveWikilinkColorArgb
import team.pharos.notes.media.DEFAULT_WAVEFORM_BAR_COUNT
import team.pharos.notes.media.NoteAttachmentHelper
import team.pharos.notes.media.VoiceMemoPlayer
import team.pharos.notes.media.VoiceWaveformExtractor

private val EditorHairlineWidth = 0.5.dp
private const val MAX_UNDO_HISTORY = 50
private const val SAVE_DEBOUNCE_MS = 450L
private const val PIN_DEBOUNCE_MS = 350L
private const val VOICE_PLAYBACK_POLL_MS = 50L
private const val ATTACHMENT_VOICE_PREFIX = "attachments/"
internal const val UNDO_COALESCE_PAUSE_MS = 600L

internal fun shouldStartNewUndoEntry(
    previousText: String,
    nextText: String,
    elapsedSinceLastEditMs: Long,
    forceBreak: Boolean = false,
): Boolean {
    if (forceBreak || elapsedSinceLastEditMs >= UNDO_COALESCE_PAUSE_MS) return true
    if (previousText == nextText) return false
    if (abs(nextText.length - previousText.length) > 1) return true
    var prefix = 0
    val maxPrefix = minOf(previousText.length, nextText.length)
    while (prefix < maxPrefix && previousText[prefix] == nextText[prefix]) prefix++
    var suffix = 0
    val maxSuffix = minOf(previousText.length - prefix, nextText.length - prefix)
    while (suffix < maxSuffix && previousText[previousText.length - 1 - suffix] == nextText[nextText.length - 1 - suffix]) suffix++
    val removedCount = previousText.length - prefix - suffix
    val insertedCount = nextText.length - prefix - suffix
    if (removedCount + insertedCount != 1) return true
    val changedChar = if (insertedCount == 1) nextText[prefix] else previousText[prefix]
    return changedChar.isWhitespace() || changedChar == '\n' || changedChar == '\r'
}

private enum class ActiveEditorOverlay {
    NOTEBOOK, COLOR, ADD_TAG, LINK, TABLE, SKETCH, VOICE_LEGAL, VOICE, REVISIONS, TRASH, MORE_FORMATTING, REMINDER, STYLE, OCR
}

private data class EditorTextStats(
    val wordCount: Int = 0, val readingMinutes: Int = 0,
    val checklistStats: ChecklistStats = ChecklistStats(checked = 0, total = 0),
)

private data class VoiceUiState(
    val activeId: Long? = null, val isPlaying: Boolean = false, val isPaused: Boolean = false,
    val positionMs: Int = 0, val durationMs: Long = 0L, val speed: Float = VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED,
)

@Composable
fun NoteEditorScreen(
    initialNote: NoteItem?, initialPlaintext: String, unlockedPassphrase: CharArray?,
    notebooks: List<Notebook>, allNotes: List<NoteItem>,
    onSave: (note: NoteItem, plaintext: String, createRevision: Boolean) -> Unit,
    onLockNote: (noteId: Long, passphrase: CharArray) -> Unit,
    onUnlockRemoveLock: (noteId: Long, passphrase: CharArray) -> Unit,
    onTogglePin: (NoteItem) -> Unit, onArchive: (NoteItem) -> Unit, onTrash: (NoteItem) -> Unit,
    onNavigateToWikilink: (targetTitle: String) -> Unit, onDismiss: () -> Unit,
    allTags: List<String> = emptyList(), revisions: List<NoteRevision> = emptyList(),
    attachments: List<NoteAttachment> = emptyList(), hasAudioPermission: Boolean = false,
    onRequestAudioPermission: () -> Unit = {}, voiceRecordingLegalConsentAcknowledged: Boolean = false,
    onAcknowledgeVoiceRecordingLegalConsent: () -> Unit = {}, onPickPhoto: () -> Unit = {},
    onSaveSketch: (relativePath: String, sizeBytes: Long) -> Unit = { _, _ -> },
    onSaveVoiceMemo: (relativePath: String, sizeBytes: Long, durationMillis: Long) -> Unit = { _, _, _ -> },
    onDeleteAttachment: (NoteAttachment) -> Unit = {}, onExportNote: (NoteExportFormat) -> Unit = {},
    onOpenBacklinks: () -> Unit = {}, onError: (String) -> Unit = {}, onOpenMarkdownCheatSheet: () -> Unit = {},
    onPreviewAttachment: ((NoteAttachment) -> Unit)? = null, onCreateCalendarEvent: (title: String) -> Unit = {},
    onSendViaMessages: (title: String, body: String) -> Unit = { _, _ -> },
    onOpenOrCreateContact: (title: String, body: String, tags: List<String>) -> Unit = { _, _, _ -> },
    onOpenFiles: () -> Unit = {}, linkColorState: NoteLinkColorState = NoteLinkColorState(),
    openAttachmentsOnlyInArca: Boolean = true, arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    onInstallArcaInSuite: () -> Unit = {}, onSetReminder: ((noteId: Long, triggerAtMillis: Long?) -> Unit)? = null,
    onUpdateAppearance: ((noteId: Long, paperStyle: NotePaperStyle, fontStyle: NoteFontStyle, badgeKey: String) -> Unit)? = null, modifier: Modifier = Modifier
) {
    val explicitUid = initialNote?.uid?.trim()?.takeIf { it.isNotEmpty() }
    val explicitId = initialNote?.id?.takeIf { it > 0L } ?: 0L
    val fallbackDraftUid = rememberSaveable(explicitUid, explicitId) { explicitUid ?: "${UUID.randomUUID()}@pharos.local" }
    val sessionKey = explicitUid ?: fallbackDraftUid
    val draftUid = sessionKey
    val observedPersistedId = remember(allNotes, draftUid, explicitId) {
        explicitId.takeIf { it > 0L } ?: allNotes.firstOrNull { it.uid == draftUid && it.id > 0L }?.id ?: 0L
    }
    var persistedNoteId by rememberSaveable(sessionKey) { mutableLongStateOf(observedPersistedId) }
    LaunchedEffect(observedPersistedId) {
        if (observedPersistedId > 0L && persistedNoteId != observedPersistedId) persistedNoteId = observedPersistedId
    }

    val isLocked = initialNote?.isLocked == true || initialNote?.hasEncryptedPayload == true
    val isArchived = initialNote?.isArchived == true
    val currentIsLocked = rememberUpdatedState(isLocked)
    val currentInitialPlaintext = rememberUpdatedState(initialPlaintext)
    val defaultNotebookId = remember(notebooks, initialNote?.notebookId) {
        initialNote?.notebookId?.takeIf { id -> notebooks.any { it.id == id } }
            ?: notebooks.firstOrNull { it.isDefault }?.id ?: notebooks.firstOrNull()?.id ?: 0L
    }
    val initialNotebookId = initialNote?.notebookId?.takeIf { id -> notebooks.any { it.id == id } } ?: defaultNotebookId
    val initialTags = if (isLocked) emptyList() else initialNote?.tags.orEmpty()

    val bodyFieldSaver = remember(sessionKey) { buildBodyFieldSaver(currentIsLocked, currentInitialPlaintext) }
    val tagsSaver = remember(sessionKey) {
        Saver<List<String>, ArrayList<String>>(
            save = { v -> if (currentIsLocked.value) null else ArrayList(v) },
            restore = { it.toList() },
        )
    }
    val snapshotSaver = remember(sessionKey) { buildSnapshotSaver(currentIsLocked, currentInitialPlaintext) }

    val resolvedOnSetReminder: (Long, Long?) -> Unit = onSetReminder ?: LocalViewModelStoreOwner.current?.let { viewModel<NotesViewModel>(viewModelStoreOwner = it)::setNoteReminder } ?: { _, _ -> }
    val resolvedOnUpdateAppearance: (Long, NotePaperStyle, NoteFontStyle, String) -> Unit = onUpdateAppearance ?: LocalViewModelStoreOwner.current?.let { viewModel<NotesViewModel>(viewModelStoreOwner = it)::updateNoteAppearance } ?: { _, _, _, _ -> }
    var title by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.title.orEmpty()) }
    var bodyField by rememberSaveable(sessionKey, stateSaver = bodyFieldSaver) {
        mutableStateOf(TextFieldValue(initialPlaintext, TextRange(initialPlaintext.length)))
    }
    var selectedNotebookId by rememberSaveable(sessionKey) { mutableLongStateOf(initialNotebookId) }
    var tags by rememberSaveable(sessionKey, stateSaver = tagsSaver) { mutableStateOf(initialTags) }
    var colorArgb by rememberSaveable(sessionKey) { mutableIntStateOf(initialNote?.colorArgb ?: 0) }
    var isPinned by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.isPinned ?: false) }
    var reminderAtMillis by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.reminderAtMillis) }
    var paperStyleName by rememberSaveable(sessionKey) { mutableStateOf((initialNote?.paperStyle ?: NotePaperStyle.PLAIN).name) }
    var fontStyleName by rememberSaveable(sessionKey) { mutableStateOf((initialNote?.fontStyle ?: NoteFontStyle.DEFAULT).name) }
    var badgeKey by rememberSaveable(sessionKey) { mutableStateOf(initialNote?.badgeKey.orEmpty()) }
    val paperStyle = NotePaperStyle.fromStorage(paperStyleName)
    val fontStyle = NoteFontStyle.fromStorage(fontStyleName)
    val noteFontFamily = remember(fontStyle) { if (fontStyle == NoteFontStyle.DEFAULT) null else fontStyle.toFontFamily() }
    var showChecklistReorder by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var isPreviewMode by rememberSaveable(sessionKey) { mutableStateOf(false) }
    var savedSnapshot by rememberSaveable(sessionKey, stateSaver = snapshotSaver) {
        mutableStateOf(SavedEditorSnapshot(initialNote?.title.orEmpty(), initialPlaintext, initialNotebookId, initialTags, initialNote?.colorArgb ?: 0, initialNote?.isPinned ?: false))
    }

    LaunchedEffect(defaultNotebookId, notebooks) {
        if (selectedNotebookId <= 0L && defaultNotebookId > 0L) {
            selectedNotebookId = defaultNotebookId
            if (savedSnapshot.notebookId <= 0L) savedSnapshot = savedSnapshot.copy(notebookId = defaultNotebookId)
        } else if (selectedNotebookId > 0L && notebooks.isNotEmpty() && notebooks.none { it.id == selectedNotebookId }) {
            selectedNotebookId = defaultNotebookId
        }
    }
    val authoritativeNote = remember(allNotes, persistedNoteId) {
        if (persistedNoteId > 0L) allNotes.firstOrNull { it.id == persistedNoteId } else null
    }
    LaunchedEffect(authoritativeNote?.id, authoritativeNote?.isPinned, authoritativeNote?.reminderAtMillis) {
        val note = authoritativeNote ?: return@LaunchedEffect
        if (isPinned != note.isPinned) isPinned = note.isPinned
        if (savedSnapshot.isPinned != note.isPinned) savedSnapshot = savedSnapshot.copy(isPinned = note.isPinned)
        if (reminderAtMillis != note.reminderAtMillis) reminderAtMillis = note.reminderAtMillis
    }

    var showOverflowMenu by remember { mutableStateOf(false) }
    var activeOverlayName by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    val activeOverlay = activeOverlayName?.let { n -> ActiveEditorOverlay.entries.firstOrNull { it.name == n } }
    val openOverlay: (ActiveEditorOverlay) -> Unit = { activeOverlayName = it.name }
    val closeOverlay: () -> Unit = { activeOverlayName = null }
    var pendingDeleteAttachmentId by rememberSaveable(sessionKey) { mutableStateOf<Long?>(null) }
    var arcaBlockDialogReasonName by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    val arcaBlockDialogReason = arcaBlockDialogReasonName?.let { n -> ArcaBlockDialogReason.entries.firstOrNull { it.name == n } }
    var lockDialogModeName by rememberSaveable(sessionKey) { mutableStateOf<String?>(null) }
    val lockDialogMode = lockDialogModeName?.let { n -> LockDialogMode.entries.firstOrNull { it.name == n } }
    val pendingDeleteAttachment = remember(attachments, pendingDeleteAttachmentId) {
        pendingDeleteAttachmentId?.let { id -> attachments.firstOrNull { it.id == id } }
    }

    var undoStack by remember(sessionKey) { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var redoStack by remember(sessionKey) { mutableStateOf<List<TextFieldValue>>(emptyList()) }
    var lastBodyEditElapsedMs by remember(sessionKey) { mutableLongStateOf(0L) }
    var isAutosaving by remember(sessionKey) { mutableStateOf(false) }
    var showAutosavedIndicator by remember(sessionKey) { mutableStateOf(false) }
    var pendingAfterPersistAction by remember(sessionKey) { mutableStateOf<(() -> Unit)?>(null) }
    val saveActionGuard = remember(sessionKey) { IdempotentActionGuard() }
    val pinActionGuard = remember(sessionKey) { IdempotentActionGuard() }
    var lastManualSaveElapsedMs by remember(sessionKey) { mutableLongStateOf(0L) }
    var lastPinToggleElapsedMs by remember(sessionKey) { mutableLongStateOf(0L) }

    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val editScrollState = rememberScrollState()
    val previewScrollState = rememberScrollState()
    val haptics = rememberPharosHaptics()
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainScope = rememberCoroutineScope()
    val voicePlayer = remember { VoiceMemoPlayer() }
    var voiceUi by remember(sessionKey) { mutableStateOf(VoiceUiState()) }
    val resetVoiceUiState: () -> Unit = { voiceUi = VoiceUiState(speed = voiceUi.speed) }
    val stopVoicePlayback: () -> Unit = { voicePlayer.stop(); voiceUi = VoiceUiState() }

    LaunchedEffect(voiceUi.isPlaying, voiceUi.activeId) {
        if (!voiceUi.isPlaying || voiceUi.activeId == null) return@LaunchedEffect
        while (voiceUi.isPlaying && voiceUi.activeId != null) {
            if (!voicePlayer.isPlaying()) {
                voiceUi = if (!voicePlayer.isPaused()) VoiceUiState(speed = voiceUi.speed) else voiceUi.copy(isPlaying = false, isPaused = true)
                break
            }
            val dur = voicePlayer.durationMs().toLong()
            voiceUi = voiceUi.copy(positionMs = voicePlayer.currentPositionMs(), durationMs = if (dur > 0L) dur else voiceUi.durationMs)
            delay(VOICE_PLAYBACK_POLL_MS)
        }
    }
    LaunchedEffect(isLocked) {
        if (isLocked) {
            if (tags.isNotEmpty()) { tags = emptyList(); savedSnapshot = savedSnapshot.copy(tags = emptyList()) }
            pendingAfterPersistAction = null; arcaBlockDialogReasonName = null
            if (activeOverlay == ActiveEditorOverlay.VOICE_LEGAL || activeOverlay == ActiveEditorOverlay.VOICE || activeOverlay == ActiveEditorOverlay.ADD_TAG) closeOverlay()
            if (voiceUi.activeId != null || voiceUi.isPlaying || voiceUi.isPaused) stopVoicePlayback()
        }
    }
    LaunchedEffect(arcaStatus) { if (arcaStatus is ArcaInstallStatus.InstalledOfficial) arcaBlockDialogReasonName = null }

    val attachmentOpenError = stringResource(R.string.notes_editor_attachment_open_error)
    val voiceMissingFileError = stringResource(R.string.notes_voice_error_missing_file)
    val voicePlaybackError = stringResource(R.string.notes_voice_error_playback)
    val shareAttachmentTitle = stringResource(R.string.notes_editor_attachment_share)
    val bodyText = bodyField.text
    val visibleTags = if (isLocked) emptyList() else tags
    val isDirty = remember(title, bodyText, selectedNotebookId, visibleTags, colorArgb, isPinned, savedSnapshot) {
        title != savedSnapshot.title || bodyText != savedSnapshot.body || selectedNotebookId != savedSnapshot.notebookId ||
            visibleTags != savedSnapshot.tags || colorArgb != savedSnapshot.colorArgb || isPinned != savedSnapshot.isPinned
    }
    val hasNoteContent = title.isNotBlank() || bodyText.isNotBlank()
    val hasExistingNote = persistedNoteId > 0L

    fun buildCurrentNote(
        pinnedOverride: Boolean = isPinned, archivedOverride: Boolean = isArchived,
        trashedOverride: Boolean = initialNote?.isTrashed ?: false, trashedAtMillisOverride: Long? = initialNote?.trashedAtMillis,
    ): NoteItem {
        val now = System.currentTimeMillis()
        return NoteItem(
            id = persistedNoteId, uid = draftUid, notebookId = if (selectedNotebookId > 0L) selectedNotebookId else defaultNotebookId,
            title = title.trim(), contentMarkdown = if (isLocked) "" else bodyText, tags = if (isLocked) emptyList() else tags,
            colorArgb = colorArgb, isPinned = pinnedOverride, isArchived = archivedOverride, isTrashed = trashedOverride,
            isLocked = isLocked, hasEncryptedPayload = initialNote?.hasEncryptedPayload ?: false,
            createdAtMillis = initialNote?.createdAtMillis?.takeIf { it > 0L } ?: now, updatedAtMillis = now, trashedAtMillis = trashedAtMillisOverride,
            reminderAtMillis = reminderAtMillis, manualSortOrder = authoritativeNote?.manualSortOrder ?: initialNote?.manualSortOrder ?: 0,
            paperStyle = paperStyle, fontStyle = fontStyle, badgeKey = badgeKey,
        )
    }
    fun persistNote(
        createRevision: Boolean, archivedOverride: Boolean = isArchived,
        trashedOverride: Boolean = initialNote?.isTrashed ?: false, trashedAtMillisOverride: Long? = initialNote?.trashedAtMillis,
    ): Boolean {
        if (isLocked && !hasExistingNote) return false
        val now = SystemClock.elapsedRealtime()
        if (createRevision && lastManualSaveElapsedMs > 0L && now - lastManualSaveElapsedMs < SAVE_DEBOUNCE_MS) return false
        var didPersist = false
        saveActionGuard.runOrSkip {
            if (createRevision) lastManualSaveElapsedMs = now
            onSave(buildCurrentNote(archivedOverride = archivedOverride, trashedOverride = trashedOverride, trashedAtMillisOverride = trashedAtMillisOverride), bodyText, createRevision)
            savedSnapshot = SavedEditorSnapshot(title, bodyText, selectedNotebookId, if (isLocked) emptyList() else tags, colorArgb, isPinned)
            didPersist = true
        }
        return didPersist
    }
    fun saveDirtyBeforeLeave() {
        if (isDirty && hasNoteContent && (!isLocked || hasExistingNote)) persistNote(createRevision = false)
    }
    fun ensurePersistedDraftThen(action: () -> Unit) {
        if (hasExistingNote) { action(); return }
        if (isLocked) { haptics.warning(); return }
        pendingAfterPersistAction = action
        if (!persistNote(createRevision = false)) { pendingAfterPersistAction = null; haptics.warning() }
        else showAutosavedIndicator = true
    }

    LaunchedEffect(persistedNoteId) {
        if (persistedNoteId > 0L) { val pending = pendingAfterPersistAction ?: return@LaunchedEffect; pendingAfterPersistAction = null; pending() }
    }
    LaunchedEffect(title, bodyText, selectedNotebookId, visibleTags, colorArgb, isPinned, isDirty, hasNoteContent, isLocked, hasExistingNote) {
        if (!isDirty || !hasNoteContent || (isLocked && !hasExistingNote)) { isAutosaving = false; return@LaunchedEffect }
        delay(800L)
        isAutosaving = true
        try { if (persistNote(createRevision = false)) showAutosavedIndicator = true } finally { isAutosaving = false }
    }

    val latestSaveDirtyBeforeLeave by rememberUpdatedState(::saveDirtyBeforeLeave)
    DisposableEffect(lifecycleOwner, voicePlayer, sessionKey) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { latestSaveDirtyBeforeLeave(); voicePlayer.release(); voiceUi = VoiceUiState() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(sessionKey) { onDispose { voiceUi = VoiceUiState(); voicePlayer.release() } }

    fun handleTogglePin() {
        val now = SystemClock.elapsedRealtime()
        if (lastPinToggleElapsedMs > 0L && now - lastPinToggleElapsedMs < PIN_DEBOUNCE_MS) return
        pinActionGuard.runOrSkip {
            lastPinToggleElapsedMs = now; haptics.tick()
            val prev = isPinned; val next = !prev; isPinned = next
            if (hasExistingNote) { onTogglePin(buildCurrentNote(pinnedOverride = prev)); savedSnapshot = savedSnapshot.copy(isPinned = next) }
        }
    }
    fun handleBack() { pendingAfterPersistAction = null; saveDirtyBeforeLeave(); onDismiss() }
    BackHandler(onBack = ::handleBack)

    val isDark = PharosTheme.colors.isDark
    val baseBackground = MaterialTheme.colorScheme.background
    val editorBackground = remember(baseBackground, colorArgb, isDark) {
        if (colorArgb == 0) baseBackground
        else Color(colorArgb).copy(alpha = if (isDark) NOTE_TINT_DARK_ALPHA else NOTE_TINT_LIGHT_ALPHA).compositeOver(baseBackground)
    }
    val selectedNotebook = remember(notebooks, selectedNotebookId) {
        notebooks.firstOrNull { it.id == selectedNotebookId } ?: notebooks.firstOrNull { it.isDefault } ?: notebooks.firstOrNull()
    }
    val defaultAccentInk = PharosTheme.colors.accentInk
    val wikilinkColorResolver = remember(persistedNoteId, draftUid, visibleTags, selectedNotebook?.colorArgb, allNotes, linkColorState, defaultAccentInk) {
        { t: String ->
            val argb = resolveWikilinkColorArgb(t, persistedNoteId, draftUid, visibleTags, selectedNotebook?.colorArgb ?: 0, allNotes, linkColorState)
            if (argb != 0) Color(argb) else defaultAccentInk
        }
    }
    val tagColorResolver = remember(linkColorState.tagColors, defaultAccentInk) {
        { tag: String -> val argb = linkColorState.tagColors[normalizeLinkTag(tag)] ?: 0; if (argb != 0) Color(argb) else defaultAccentInk }
    }

    var textStats by remember(sessionKey) { mutableStateOf(EditorTextStats()) }
    var hasComputedInitialStats by remember(sessionKey) { mutableStateOf(false) }
    LaunchedEffect(bodyText) {
        if (hasComputedInitialStats) delay(250L)
        val snapshot = bodyText
        textStats = withContext(Dispatchers.Default) {
            val words = WikilinkParser.countWords(snapshot)
            val minutes = if (words == 0) 0 else maxOf(1, (words + 199) / 200)
            EditorTextStats(words, minutes, WikilinkParser.countChecklist(snapshot))
        }
        hasComputedInitialStats = true
    }

    val previewBlockCache = remember(sessionKey) { PreviewBlockCache() }
    val parsedBlocks = remember(bodyText, isPreviewMode) {
        if (!isPreviewMode || previewBlockCache.source == bodyText) previewBlockCache.blocks
        else MarkdownBlockParser.parseBlocks(bodyText).also { previewBlockCache.source = bodyText; previewBlockCache.blocks = it }
    }

    fun updateBodyField(next: TextFieldValue, recordUndo: Boolean = true, forceBreak: Boolean = false) {
        if (recordUndo && next.text != bodyField.text) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = if (lastBodyEditElapsedMs <= 0L) UNDO_COALESCE_PAUSE_MS else (now - lastBodyEditElapsedMs).coerceAtLeast(0L)
            if (undoStack.isEmpty() || shouldStartNewUndoEntry(bodyField.text, next.text, elapsed, forceBreak)) {
                undoStack = (undoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
            }
            redoStack = emptyList(); lastBodyEditElapsedMs = now
        }
        bodyField = next
    }
    fun performUndo() {
        val prev = undoStack.lastOrNull() ?: return
        haptics.tick(); undoStack = undoStack.dropLast(1); redoStack = (redoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
        lastBodyEditElapsedMs = 0L; bodyField = prev
    }
    fun performRedo() {
        val next = redoStack.lastOrNull() ?: return
        haptics.tick(); redoStack = redoStack.dropLast(1); undoStack = (undoStack + bodyField).takeLast(MAX_UNDO_HISTORY)
        lastBodyEditElapsedMs = 0L; bodyField = next
    }
    fun applyWrap(prefix: String, suffix: String) {
        val (u, r) = MarkdownBlockParser.insertAroundSelection(bodyField.text, bodyField.selection.min, bodyField.selection.max, prefix, suffix)
        val s = r.first.coerceIn(0, u.length)
        updateBodyField(TextFieldValue(u, TextRange(s, r.last.coerceIn(s, u.length))), forceBreak = true)
    }
    fun applyLinePrefix(prefix: String) {
        val (u, c) = MarkdownBlockParser.prefixCurrentLine(bodyField.text, bodyField.selection.min, prefix)
        updateBodyField(TextFieldValue(u, TextRange(c.coerceIn(0, u.length))), forceBreak = true)
    }
    fun applyDivider() {
        val cur = bodyField.text; val start = bodyField.selection.min.coerceIn(0, cur.length)
        val (u, r) = MarkdownBlockParser.insertAroundSelection(cur, start, bodyField.selection.max, if (start > 0 && cur[start - 1] != '\n') "\n---\n" else "---\n", "")
        updateBodyField(TextFieldValue(u, TextRange(r.last.coerceIn(0, u.length))), forceBreak = true)
    }
    fun insertBlockMarkdown(markdown: String) {
        val cur = bodyField.text; val start = bodyField.selection.min.coerceIn(0, cur.length); val end = bodyField.selection.max.coerceIn(start, cur.length)
        val lead = when { start == 0 || (cur[start - 1] == '\n' && (start < 2 || cur[start - 2] == '\n')) -> ""; cur[start - 1] == '\n' -> "\n"; else -> "\n\n" }
        val ins = "$lead$markdown${if (end < cur.length && cur[end] == '\n') "\n" else "\n\n"}"
        val u = buildString(cur.length + ins.length) { append(cur, 0, start); append(ins); append(cur, end, cur.length) }
        updateBodyField(TextFieldValue(u, TextRange((start + ins.length).coerceIn(0, u.length))), forceBreak = true)
    }

    fun handleVoiceCompletion(id: Long) { mainScope.launch(Dispatchers.Main.immediate) { if (voiceUi.activeId == id) resetVoiceUiState() } }
    fun handleVoicePlayPause(attachment: NoteAttachment) {
        if (isLocked) return
        val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(context, attachment.relativePath)
        if (file == null || !file.isFile) { haptics.warning(); if (voiceUi.activeId == attachment.id) stopVoicePlayback(); onError(voiceMissingFileError); return }
        if (voiceUi.activeId == attachment.id && voiceUi.isPlaying) {
            haptics.tick(); voicePlayer.pause(); voiceUi = voiceUi.copy(positionMs = voicePlayer.currentPositionMs(), isPlaying = false, isPaused = true); return
        }
        val isResuming = voiceUi.activeId == attachment.id && voiceUi.isPaused
        if (voicePlayer.play(file) { handleVoiceCompletion(attachment.id) }) {
            haptics.tick()
            voiceUi = voiceUi.copy(activeId = attachment.id, positionMs = if (isResuming) voiceUi.positionMs else 0, durationMs = maxOf(attachment.durationMillis ?: 0L, voicePlayer.durationMs().toLong()).coerceAtLeast(0L), isPlaying = true, isPaused = false)
        } else { haptics.warning(); resetVoiceUiState(); onError(voicePlaybackError) }
    }
    fun handleVoiceSeek(attachment: NoteAttachment, fraction: Float) {
        if (isLocked) return
        val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(context, attachment.relativePath)
        if (file == null || !file.isFile) { haptics.warning(); onError(voiceMissingFileError); return }
        val knownDur = (if (voiceUi.activeId == attachment.id) maxOf(attachment.durationMillis ?: 0L, voiceUi.durationMs, voicePlayer.durationMs().toLong()) else attachment.durationMillis ?: 0L).coerceAtLeast(0L)
        val targetMs = VoiceWaveformExtractor.positionMsForFraction(fraction, knownDur)
        if (voiceUi.activeId == attachment.id && voicePlayer.activeFilePath() == file.absolutePath) {
            if (voicePlayer.seekTo(targetMs)) voiceUi = voiceUi.copy(positionMs = targetMs); return
        }
        if (voicePlayer.prepareAndSeek(file, targetMs, autoPlay = false) { handleVoiceCompletion(attachment.id) }) {
            val dur = maxOf(attachment.durationMillis ?: 0L, voicePlayer.durationMs().toLong()).coerceAtLeast(0L)
            val clamped = VoiceWaveformExtractor.positionMsForFraction(fraction, dur)
            if (clamped != targetMs) voicePlayer.seekTo(clamped)
            voiceUi = voiceUi.copy(activeId = attachment.id, durationMs = dur, positionMs = clamped, isPlaying = false, isPaused = true)
        } else { haptics.warning(); onError(voicePlaybackError) }
    }
    fun handleVoiceCycleSpeed() {
        if (isLocked) return
        val next = nextVoicePlaybackSpeed(voiceUi.speed)
        if (voicePlayer.setPlaybackSpeed(next)) { haptics.tick(); voiceUi = voiceUi.copy(speed = next) }
    }
    fun handleAttachmentClick(attachment: NoteAttachment) {
        if (isLocked) return
        if (attachment.kind == AttachmentKind.VOICE) { handleVoicePlayPause(attachment); return }
        val path = attachment.relativePath.trim().removePrefix(ATTACHMENT_VOICE_PREFIX)
        if (openAttachmentsOnlyInArca && (attachment.kind == AttachmentKind.IMAGE || onPreviewAttachment == null)) {
            val uri = NoteAttachmentHelper.getShareableUri(context, path) ?: run { haptics.warning(); onError(attachmentOpenError); return }
            when (ArcaSafeOpener.openInArca(context, uri, attachment.mimeType, path.substringAfterLast('/').takeIf { it.isNotBlank() })) {
                ArcaOpenResult.Opened -> haptics.tick()
                ArcaOpenResult.ArcaNotInstalled -> { haptics.warning(); arcaBlockDialogReasonName = ArcaBlockDialogReason.NOT_INSTALLED.name }
                ArcaOpenResult.ArcaSignatureUntrusted -> { haptics.warning(); arcaBlockDialogReasonName = ArcaBlockDialogReason.UNTRUSTED_SIGNATURE.name }
                ArcaOpenResult.InvalidUri, ArcaOpenResult.LaunchFailed -> { haptics.warning(); onError(attachmentOpenError) }
            }
            return
        }
        if (onPreviewAttachment != null) { haptics.tick(); onPreviewAttachment(attachment); return }
        val uri = NoteAttachmentHelper.getShareableUri(context, path) ?: run { onError(attachmentOpenError); return }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = attachment.mimeType.ifBlank { "*/*" }; putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(shareAttachmentTitle, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, shareAttachmentTitle)) }.onFailure { onError(attachmentOpenError) }
    }

    val autocompleteTrigger = remember(bodyField.text, bodyField.selection.start, bodyField.selection.collapsed) {
        if (bodyField.selection.collapsed) EditorAutocompleteDetector.detectTrigger(bodyField.text, bodyField.selection.start) else null
    }
    val wikilinkCandidates = remember(allNotes, persistedNoteId) {
        val excl = if (persistedNoteId > 0L) persistedNoteId else -1L
        allNotes
            .filter { !it.isTrashed && !it.isLocked && !it.hasEncryptedPayload && it.title.isNotBlank() && it.id != excl }
            .sortedByDescending { it.updatedAtMillis }
    }
    fun handleLinkToolbarClick() {
        if (!bodyField.selection.collapsed || wikilinkCandidates.isEmpty()) applyWrap("[[", "]]") else openOverlay(ActiveEditorOverlay.LINK)
    }
    val voiceAttachments = remember(attachments) { attachments.filter { it.kind == AttachmentKind.VOICE } }
    val otherAttachments = remember(attachments) { attachments.filter { it.kind != AttachmentKind.VOICE } }
    val openReminderDialog = { ensurePersistedDraftThen { haptics.tick(); openOverlay(ActiveEditorOverlay.REMINDER) } }
    val hasActiveReminder = reminderAtMillis?.let { it > System.currentTimeMillis() } == true

    Surface(modifier = modifier.fillMaxSize(), color = editorBackground, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            EditorTopBar(
                isPreviewMode = isPreviewMode, isPinned = isPinned, isLocked = isLocked, isArchived = isArchived,
                canUndo = undoStack.isNotEmpty(), canRedo = redoStack.isNotEmpty(), showOverflowMenu = showOverflowMenu,
                onBack = ::handleBack, onUndo = ::performUndo, onRedo = ::performRedo, onTogglePin = ::handleTogglePin,
                onToggleMode = { preview ->
                    if (isPreviewMode != preview) {
                        haptics.tick()
                        if (preview) { if (activeOverlay == ActiveEditorOverlay.MORE_FORMATTING) closeOverlay(); focusManager.clearFocus(); keyboardController?.hide() }
                        isPreviewMode = preview
                    }
                },
                onLockClick = { ensurePersistedDraftThen { haptics.tick(); lockDialogModeName = if (isLocked) LockDialogMode.UNLOCK_REMOVE.name else LockDialogMode.LOCK.name } },
                onOverflowExpandedChange = { showOverflowMenu = it },
                onHistoryClick = { ensurePersistedDraftThen { openOverlay(ActiveEditorOverlay.REVISIONS) } },
                onBacklinksClick = { ensurePersistedDraftThen { saveDirtyBeforeLeave(); onOpenBacklinks() } },
                onExportClick = { fmt -> saveDirtyBeforeLeave(); onExportNote(fmt) },
                onCreateCalendarEventClick = { haptics.tick(); onCreateCalendarEvent(title.trim()) },
                onSendViaMessagesClick = { haptics.tick(); onSendViaMessages(title.trim(), bodyText) },
                onOpenOrCreateContactClick = { haptics.tick(); onOpenOrCreateContact(title.trim(), bodyText, visibleTags) },
                onOpenFilesClick = { haptics.tick(); onOpenFiles() },
                onArchiveClick = {
                    ensurePersistedDraftThen {
                        haptics.tick()
                        if (isDirty && hasNoteContent && (!isLocked || hasExistingNote)) persistNote(createRevision = false, archivedOverride = !isArchived)
                        onArchive(buildCurrentNote(archivedOverride = isArchived))
                    }
                },
                onTrashClick = {
                    if (!hasExistingNote && !hasNoteContent) onDismiss() else ensurePersistedDraftThen { haptics.warning(); openOverlay(ActiveEditorOverlay.TRASH) }
                },
                onNotebookClick = if (notebooks.isNotEmpty()) ({ openOverlay(ActiveEditorOverlay.NOTEBOOK) }) else null,
                onColorClick = { openOverlay(ActiveEditorOverlay.COLOR) },
                onAddTagClick = if (!isLocked) ({ openOverlay(ActiveEditorOverlay.ADD_TAG) }) else null,
                onHelpClick = { haptics.tick(); onOpenMarkdownCheatSheet() },
                hasActiveReminder = hasActiveReminder, onReminderClick = openReminderDialog,
                onAppearanceClick = { haptics.tick(); openOverlay(ActiveEditorOverlay.STYLE) },
                onOcrClick = { haptics.tick(); openOverlay(ActiveEditorOverlay.OCR) },
            )
            HorizontalDivider(thickness = EditorHairlineWidth, color = PharosTheme.colors.hairline)

            NotePaperBackground(paperStyle = paperStyle, isDark = isDark, modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxSize().verticalScroll(if (isPreviewMode) previewScrollState else editScrollState)) {
                    Spacer(modifier = Modifier.height(PharosSpacing.sm))
                    EditorTitleField(value = title, onValueChange = { title = it }, readOnly = isPreviewMode, isLocked = isLocked, fontFamily = noteFontFamily, modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal))
                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                    EditorMetadataStrip(
                        notebookName = selectedNotebook?.name ?: stringResource(R.string.notes_editor_notebook_fallback),
                        notebookColorArgb = selectedNotebook?.colorArgb ?: 0, colorArgb = colorArgb,
                        tags = visibleTags, tagColors = linkColorState.tagColors, isLocked = isLocked,
                        onNotebookClick = { if (notebooks.isNotEmpty()) openOverlay(ActiveEditorOverlay.NOTEBOOK) },
                        onColorClick = { openOverlay(ActiveEditorOverlay.COLOR) },
                        onAddTagClick = { if (!isLocked) openOverlay(ActiveEditorOverlay.ADD_TAG) },
                        onRemoveTag = { t -> if (!isLocked) { haptics.tick(); tags = tags.filterNot { it == t } } },
                        reminderAtMillis = reminderAtMillis, onReminderClick = openReminderDialog,
                        badgeKey = badgeKey, onAppearanceClick = { haptics.tick(); openOverlay(ActiveEditorOverlay.STYLE) },
                        onOcrClick = if (!isPreviewMode) ({ haptics.tick(); openOverlay(ActiveEditorOverlay.OCR) }) else null,
                    )
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.screenHorizontal)) {
                        if (otherAttachments.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(PharosSpacing.xs))
                            EditorAttachmentStrip(
                                attachments = otherAttachments,
                                onAttachmentClick = ::handleAttachmentClick,
                                onRequestDelete = { att -> haptics.warning(); pendingDeleteAttachmentId = att.id },
                            )
                        }
                        if (voiceAttachments.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(PharosSpacing.xs))
                            VoiceAttachmentsSection(
                                voiceAttachments = voiceAttachments, voiceUi = voiceUi, isLocked = isLocked,
                                onPlayPause = ::handleVoicePlayPause, onSeekFraction = ::handleVoiceSeek, onCycleSpeed = ::handleVoiceCycleSpeed,
                                onRequestDelete = { att -> if (!isLocked) { haptics.warning(); pendingDeleteAttachmentId = att.id } },
                            )
                        }
                        EditorChecklistReorderSection(
                            bodyText = bodyText, expanded = showChecklistReorder,
                            onToggleExpanded = { haptics.tick(); showChecklistReorder = !showChecklistReorder },
                            onMoveChecklistItem = { from, to ->
                                val u = moveChecklistLine(bodyField.text, from, to)
                                if (u != bodyField.text) { haptics.tick(); updateBodyField(TextFieldValue(u, TextRange(bodyField.selection.start.coerceIn(0, u.length), bodyField.selection.end.coerceIn(0, u.length))), forceBreak = true) }
                            },
                        )
                        Spacer(modifier = Modifier.height(PharosSpacing.md))
                        if (isPreviewMode) {
                            WithNoteFontStyle(fontStyle = fontStyle) {
                                MarkdownPreviewContent(
                                    blocks = parsedBlocks, resolveWikilinkColor = wikilinkColorResolver, resolveTagColor = tagColorResolver,
                                    onToggleChecklist = { lineIndex ->
                                        val cur = bodyField; val u = MarkdownBlockParser.toggleChecklistAtLine(cur.text, lineIndex)
                                        if (u != cur.text) { haptics.tick(); updateBodyField(TextFieldValue(u, TextRange(cur.selection.start.coerceIn(0, u.length), cur.selection.end.coerceIn(0, u.length))), forceBreak = true) }
                                    },
                                    onWikilinkClick = { t -> haptics.tick(); saveDirtyBeforeLeave(); onNavigateToWikilink(t) },
                                    modifier = Modifier.fillMaxWidth().padding(bottom = PharosSpacing.xxl),
                                )
                            }
                        } else {
                            EditorBodyField(
                                value = bodyField, onValueChange = { updateBodyField(it) }, isLocked = isLocked, fontFamily = noteFontFamily,
                                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 360.dp).padding(bottom = PharosSpacing.xxl),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = !isPreviewMode, enter = fadeIn(), exit = fadeOut()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    EditorAutocompleteBar(
                        trigger = if (isLocked) null else autocompleteTrigger, allNotes = allNotes, allTags = allTags,
                        currentNoteId = if (hasExistingNote) persistedNoteId else -1L,
                        onSelectSuggestion = { suggestion ->
                            val trigger = autocompleteTrigger ?: return@EditorAutocompleteBar
                            val (txt, cur) = EditorAutocompleteDetector.applySuggestion(bodyField.text, bodyField.selection.start, trigger, suggestion)
                            updateBodyField(TextFieldValue(txt, TextRange(cur.coerceIn(0, txt.length))), forceBreak = true)
                        },
                    )
                    HorizontalDivider(thickness = EditorHairlineWidth, color = PharosTheme.colors.hairline)
                    EasyNotesFormattingBar(
                        onChecklist = { haptics.tick(); applyLinePrefix("- [ ] ") }, onBold = { haptics.tick(); applyWrap("**", "**") },
                        onItalic = { haptics.tick(); applyWrap("*", "*") }, onBulletList = { haptics.tick(); applyLinePrefix("- ") },
                        onPhoto = { ensurePersistedDraftThen(onPickPhoto) },
                        onVoice = {
                            ensurePersistedDraftThen {
                                if (!isLocked) { stopVoicePlayback(); openOverlay(if (!voiceRecordingLegalConsentAcknowledged) ActiveEditorOverlay.VOICE_LEGAL else ActiveEditorOverlay.VOICE) }
                            }
                        },
                        onOpenMoreFormatting = { haptics.tick(); openOverlay(ActiveEditorOverlay.MORE_FORMATTING) },
                        containerColor = editorBackground, voiceEnabled = !isLocked,
                    )
                }
            }

            HorizontalDivider(thickness = EditorHairlineWidth, color = PharosTheme.colors.hairline)
            EditorStatusFooter(
                wordCount = textStats.wordCount, readingMinutes = textStats.readingMinutes, checklistStats = textStats.checklistStats,
                isSaving = isAutosaving, isDirty = isDirty && (hasNoteContent || hasExistingNote),
                hasSavedNote = hasExistingNote || showAutosavedIndicator, containerColor = editorBackground,
            )
        }
    }

    NoteEditorModalHost(
        hasExistingNote = hasExistingNote, isLocked = isLocked,
        showNotebookDialog = activeOverlay == ActiveEditorOverlay.NOTEBOOK, notebooks = notebooks, selectedNotebookId = selectedNotebookId,
        onSelectNotebook = { id -> haptics.tick(); selectedNotebookId = id; closeOverlay() }, onDismissNotebookDialog = closeOverlay,
        showColorDialog = activeOverlay == ActiveEditorOverlay.COLOR, selectedColorArgb = colorArgb,
        onSelectColor = { c -> haptics.tick(); colorArgb = c; closeOverlay() }, onDismissColorDialog = closeOverlay,
        showAddTagDialog = activeOverlay == ActiveEditorOverlay.ADD_TAG,
        onAddTag = { raw -> val n = raw.trim().removePrefix("#").trim().lowercase(Locale.ROOT); if (n.isNotEmpty() && n !in tags) { haptics.tick(); tags = tags + n }; closeOverlay() },
        onDismissAddTagDialog = closeOverlay, showLinkDialog = activeOverlay == ActiveEditorOverlay.LINK, wikilinkCandidates = wikilinkCandidates,
        resolveWikilinkColor = { c -> val argb = resolveWikilinkColorArgb(c.title, persistedNoteId, draftUid, visibleTags, selectedNotebook?.colorArgb ?: 0, allNotes, linkColorState); if (argb != 0) Color(argb) else null },
        onSelectWikilinkTitle = { t ->
            val (u, r) = MarkdownBlockParser.insertAroundSelection(bodyField.text, bodyField.selection.min, bodyField.selection.max, "[[$t]]", "")
            haptics.tick(); updateBodyField(TextFieldValue(u, TextRange(r.last.coerceIn(0, u.length))), forceBreak = true); closeOverlay()
        },
        onInsertEmptyWikilink = { haptics.tick(); applyWrap("[[", "]]"); closeOverlay() }, onDismissLinkDialog = closeOverlay,
        showTrashDialog = activeOverlay == ActiveEditorOverlay.TRASH,
        onConfirmTrash = {
            haptics.warning(); closeOverlay()
            if (isDirty && hasNoteContent && (!isLocked || hasExistingNote)) persistNote(createRevision = false, trashedOverride = true, trashedAtMillisOverride = System.currentTimeMillis())
            onTrash(buildCurrentNote())
        },
        onDismissTrashDialog = closeOverlay, lockDialogMode = lockDialogMode,
        onConfirmLockPassphrase = { mode, chars -> haptics.confirm(); lockDialogModeName = null; if (mode == LockDialogMode.LOCK) onLockNote(persistedNoteId, chars) else onUnlockRemoveLock(persistedNoteId, chars) },
        onDismissLockDialog = { lockDialogModeName = null }, showTableSheet = activeOverlay == ActiveEditorOverlay.TABLE,
        onInsertTable = { md -> haptics.tick(); insertBlockMarkdown(md); closeOverlay() }, onDismissTableSheet = closeOverlay,
        showSketchSheet = activeOverlay == ActiveEditorOverlay.SKETCH,
        onSaveSketch = { path, size -> haptics.confirm(); onSaveSketch(path, size); closeOverlay() },
        onDismissSketchSheet = closeOverlay, onSketchError = onError, showVoiceLegalDialog = activeOverlay == ActiveEditorOverlay.VOICE_LEGAL,
        onAcknowledgeVoiceLegal = { haptics.confirm(); onAcknowledgeVoiceRecordingLegalConsent(); openOverlay(ActiveEditorOverlay.VOICE) },
        onDismissVoiceLegalDialog = { haptics.tick(); closeOverlay() }, showVoiceSheet = activeOverlay == ActiveEditorOverlay.VOICE,
        hasAudioPermission = hasAudioPermission, onRequestAudioPermission = onRequestAudioPermission,
        onSaveVoiceMemo = { p, s, d -> haptics.confirm(); onSaveVoiceMemo(p, s, d); closeOverlay() }, onDismissVoiceSheet = closeOverlay,
        showRevisionsSheet = activeOverlay == ActiveEditorOverlay.REVISIONS, revisions = revisions, currentWordCount = textStats.wordCount,
        onRestoreRevision = { rev ->
            haptics.confirm(); persistNote(createRevision = true); title = rev.title
            updateBodyField(TextFieldValue(rev.contentMarkdown, TextRange(rev.contentMarkdown.length)), forceBreak = true); closeOverlay()
        },
        onDismissRevisionsSheet = closeOverlay, pendingDeleteAttachment = pendingDeleteAttachment,
        onConfirmDeleteAttachment = { t -> haptics.warning(); if (voiceUi.activeId == t.id) stopVoicePlayback(); pendingDeleteAttachmentId = null; onDeleteAttachment(t) },
        onDismissDeleteAttachment = { pendingDeleteAttachmentId = null }, arcaBlockDialogReason = arcaBlockDialogReason,
        onInstallArca = { haptics.tick(); arcaBlockDialogReasonName = null; onInstallArcaInSuite() },
        onDismissArcaDialog = { haptics.tick(); arcaBlockDialogReasonName = null },
        showMoreFormattingSheet = activeOverlay == ActiveEditorOverlay.MORE_FORMATTING,
        onDismissMoreFormattingSheet = closeOverlay, moreFormattingSheetTitle = null,
        showReminderDialog = activeOverlay == ActiveEditorOverlay.REMINDER, currentReminderAtMillis = reminderAtMillis,
        onScheduleReminder = { ts -> haptics.confirm(); reminderAtMillis = ts; resolvedOnSetReminder(persistedNoteId, ts); closeOverlay() },
        onClearReminder = { haptics.tick(); reminderAtMillis = null; resolvedOnSetReminder(persistedNoteId, null); closeOverlay() },
        onDismissReminderDialog = closeOverlay,
        moreFormattingSheetContent = {
            MoreFormattingSheetContent(
                onHeading1 = { haptics.tick(); applyLinePrefix("# ") }, onHeading2 = { haptics.tick(); applyLinePrefix("## ") },
                onHeading3 = { haptics.tick(); applyLinePrefix("### ") }, onStrike = { haptics.tick(); applyWrap("~~", "~~") },
                onInlineCode = { haptics.tick(); applyWrap("`", "`") }, onCodeBlock = { haptics.tick(); applyWrap("```\n", "\n```") },
                onQuote = { haptics.tick(); applyLinePrefix("> ") }, onCallout = { haptics.tick(); applyLinePrefix("> [!NOTE] ") },
                onDivider = { haptics.tick(); applyDivider() }, onNumberedList = { haptics.tick(); applyLinePrefix("1. ") },
                onLink = { haptics.tick(); handleLinkToolbarClick() }, onTable = { haptics.tick(); openOverlay(ActiveEditorOverlay.TABLE) },
                onSketch = { ensurePersistedDraftThen { openOverlay(ActiveEditorOverlay.SKETCH) } },
                onHelp = { haptics.tick(); onOpenMarkdownCheatSheet() }, onDismiss = closeOverlay,
            )
        },
    )
    NoteAppearanceAndOcrModalHost(
        showStyleSheet = activeOverlay == ActiveEditorOverlay.STYLE, selectedColorArgb = colorArgb,
        selectedPaperStyle = paperStyle, selectedFontStyle = fontStyle, selectedBadgeKey = badgeKey,
        onColorSelected = { c -> haptics.tick(); colorArgb = c },
        onPaperStyleSelected = { p -> haptics.tick(); paperStyleName = p.name; if (hasExistingNote) resolvedOnUpdateAppearance(persistedNoteId, p, fontStyle, badgeKey) },
        onFontStyleSelected = { f -> haptics.tick(); fontStyleName = f.name; if (hasExistingNote) resolvedOnUpdateAppearance(persistedNoteId, paperStyle, f, badgeKey) },
        onBadgeSelected = { b -> haptics.tick(); badgeKey = b; if (hasExistingNote) resolvedOnUpdateAppearance(persistedNoteId, paperStyle, fontStyle, b) },
        onDismissStyleSheet = closeOverlay, showOcrSheet = activeOverlay == ActiveEditorOverlay.OCR,
        openAttachmentsOnlyInArca = openAttachmentsOnlyInArca, allowCreateNewNote = false,
        onInsertOcrText = { extracted -> insertOcrTextIntoField(bodyField, extracted)?.let { next -> haptics.confirm(); updateBodyField(next, forceBreak = true) } },
        onCreateNewNoteFromOcr = {}, onDismissOcrSheet = closeOverlay,
    )
}

@Composable
private fun VoiceAttachmentsSection(
    voiceAttachments: List<NoteAttachment>, voiceUi: VoiceUiState, isLocked: Boolean,
    onPlayPause: (NoteAttachment) -> Unit, onSeekFraction: (NoteAttachment, Float) -> Unit,
    onCycleSpeed: () -> Unit, onRequestDelete: (NoteAttachment) -> Unit,
) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
        voiceAttachments.forEach { voiceAttachment ->
            key(voiceAttachment.id, voiceAttachment.relativePath) {
                val fallbackBars = remember(voiceAttachment.relativePath, voiceAttachment.sizeBytes) {
                    VoiceWaveformExtractor.fallbackEnvelope("${voiceAttachment.relativePath}:${voiceAttachment.sizeBytes}", DEFAULT_WAVEFORM_BAR_COUNT)
                }
                var waveformBars by remember(voiceAttachment.relativePath) { mutableStateOf(fallbackBars) }
                LaunchedEffect(voiceAttachment.relativePath) {
                    val extracted = withContext(Dispatchers.IO) {
                        val file = NoteAttachmentHelper.resolveContainedVoiceMemoFile(context, voiceAttachment.relativePath)
                        if (file != null && file.isFile) VoiceWaveformExtractor.extractWaveform(file, DEFAULT_WAVEFORM_BAR_COUNT) else null
                    }
                    if (extracted != null) waveformBars = extracted
                }
                val isCardActive = voiceUi.activeId == voiceAttachment.id
                val cardDurationMs = if (isCardActive) maxOf(voiceAttachment.durationMillis ?: 0L, voiceUi.durationMs) else voiceAttachment.durationMillis ?: 0L
                VoiceMemoPlayerCard(
                    attachment = voiceAttachment, waveformBars = waveformBars, isActive = isCardActive,
                    isPlaying = isCardActive && voiceUi.isPlaying, positionMs = if (isCardActive) voiceUi.positionMs else 0,
                    durationMs = cardDurationMs, playbackSpeed = voiceUi.speed, enabled = !isLocked,
                    onPlayPause = { onPlayPause(voiceAttachment) }, onSeekFraction = { onSeekFraction(voiceAttachment, it) },
                    onCycleSpeed = onCycleSpeed, onRequestDelete = { onRequestDelete(voiceAttachment) },
                )
            }
        }
    }
}
