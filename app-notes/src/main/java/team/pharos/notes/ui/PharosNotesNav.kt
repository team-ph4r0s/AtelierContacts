package team.pharos.notes.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.SupportLinks
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosMotion
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.interop.ArcaSafeOpener
import team.pharos.interop.DeepLinkEvent
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.notes.BuildConfig
import team.pharos.notes.MAX_INCOMING_BODY_LENGTH
import team.pharos.notes.MAX_INCOMING_CONTACT_REF_LENGTH
import team.pharos.notes.MAX_INCOMING_LABEL_LENGTH
import team.pharos.notes.MAX_INCOMING_TITLE_LENGTH
import team.pharos.notes.NUMERIC_ID_UID_PREFIX
import team.pharos.notes.R
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.Notebook
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.normalizeIncomingTags
import team.pharos.notes.sanitizeIncomingExtra
import team.pharos.notes.sanitizeNoteDeepLink
import team.pharos.notes.sync.NotesSyncController
import team.pharos.sync.SyncProviderType
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdatePreferences

private const val FLAVOR_OFFLINE = "offline"
private const val PHAROS_NOTES_REPO_NAME = "PharosNotes"
private const val PHAROS_NOTES_RELEASES_URL =
    "https://github.com/team-ph4r0s/PharosNotes/releases"
private const val ALLOWED_RELEASE_HOST = "github.com"
private const val ALLOWED_RELEASE_PATH_PREFIX = "/team-ph4r0s/PharosNotes/"
private const val DEFAULT_ZIP_FILENAME = "pharos-notes.zip"
private const val DEFAULT_VAULT_FILENAME = "pharos-notes.phvault"
private const val MAX_SMS_EXCERPT_CHARS = 180
private const val MAX_OUTGOING_CALENDAR_TITLE_ENCODED_CHARS = 360
private const val MAX_OUTGOING_SMS_BODY_ENCODED_CHARS = 420
private const val MAX_OUTGOING_CONTACT_NAME_ENCODED_CHARS = 320
private const val MAX_OUTGOING_CONTACT_PHONE_CHARS = 32
private const val MAX_OUTGOING_CONTACT_PHONE_ENCODED_CHARS = 64
private val PHONE_CANDIDATE_REGEX = Regex("""(?<!\d)(?:\+?\(?\d[\d\s\-()]{5,}\d)(?!\d)""")
private val ISO_DATE_ONLY_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")
private val VAULT_IMPORT_MIME_TYPES = arrayOf("application/octet-stream", "*/*")
private val NotebookColorDotSize = 14.dp
private val DefaultBadgeMaxWidth = 104.dp
private val ColorSwatchSize = 36.dp
private val ActionIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val DialogChevronSize = 20.dp
private val HairlineWidth = 0.5.dp
private val SelectedRingWidth = 2.dp
private val SpeedDialIconBadgeSize = 36.dp
private val SpeedDialIconEndPadding = 10.dp
private val SpeedDialOptionVerticalPadding = 6.dp
private val SpeedDialShadowElevation = 4.dp
private const val SPEED_DIAL_SCRIM_ALPHA = 0.36f
private const val FAB_EXPANDED_ROTATION_DEG = 45f
internal const val QUICK_CREATE_CHECKLIST_TEMPLATE = "- [ ] "
private const val MAX_NUMERIC_NOTE_ID_DIGITS = 19

internal fun parseNumericNoteIdFromUid(noteUid: String?): Long? {
    if (noteUid.isNullOrEmpty() || !noteUid.startsWith(NUMERIC_ID_UID_PREFIX)) return null
    val digits = noteUid.removePrefix(NUMERIC_ID_UID_PREFIX)
    if (digits.isEmpty() || digits.length > MAX_NUMERIC_NOTE_ID_DIGITS || digits[0] == '0') return null
    for (ch in digits) {
        if (ch !in '0'..'9') return null
    }
    val parsed = digits.toLongOrNull() ?: return null
    return parsed.takeIf { it > 0L }
}

internal enum class NotesTopOverlay {
    NONE,
    EDITOR,
    GRAPH,
    HELP_GUIDE,
    CLOUD_SYNC,
    AUDIT_LOG,
}

@Immutable
internal data class IncomingNoteDraft(
    val title: String,
    val body: String,
    val tags: List<String>,
)

internal fun resolveNotesTopOverlay(
    showEditor: Boolean,
    showGraph: Boolean,
    showHelpGuide: Boolean,
    showCloudSync: Boolean,
    showAuditLog: Boolean,
): NotesTopOverlay = when {
    showAuditLog -> NotesTopOverlay.AUDIT_LOG
    showCloudSync -> NotesTopOverlay.CLOUD_SYNC
    showHelpGuide -> NotesTopOverlay.HELP_GUIDE
    showGraph -> NotesTopOverlay.GRAPH
    showEditor -> NotesTopOverlay.EDITOR
    else -> NotesTopOverlay.NONE
}

internal fun resolveTabTransitionFilterMode(
    targetTab: PharosNotesTab,
    currentFilterMode: NoteFilterMode,
): NoteFilterMode = when {
    targetTab == PharosNotesTab.ARCHIVE -> NoteFilterMode.ARCHIVED
    targetTab == PharosNotesTab.NOTES && currentFilterMode == NoteFilterMode.ARCHIVED -> NoteFilterMode.ALL
    else -> currentFilterMode
}

internal fun buildIncomingNoteDraft(
    link: PharosDeepLink.CreateNote,
    isRussian: Boolean,
): IncomingNoteDraft {
    val cleanTitle = sanitizeIncomingExtra(
        raw = link.title,
        maxLength = MAX_INCOMING_TITLE_LENGTH,
        allowMultiline = false,
    ).orEmpty()
    val cleanBody = if (link.body == QUICK_CREATE_CHECKLIST_TEMPLATE) {
        QUICK_CREATE_CHECKLIST_TEMPLATE
    } else {
        sanitizeIncomingExtra(
            raw = link.body,
            maxLength = MAX_INCOMING_BODY_LENGTH,
            allowMultiline = true,
        ).orEmpty()
    }
    val cleanLabel = sanitizeIncomingExtra(
        raw = link.label,
        maxLength = MAX_INCOMING_LABEL_LENGTH,
        allowMultiline = false,
    )
    val cleanContactRef = sanitizeIncomingExtra(
        raw = link.contactRef,
        maxLength = MAX_INCOMING_CONTACT_REF_LENGTH,
        allowMultiline = false,
    )
    val parsedTags = normalizeIncomingTags(
        rawTags = link.tags,
        rawLabel = cleanLabel,
    )
    val headerParts = buildList {
        if (cleanLabel != null) {
            add(cleanLabel)
        }
        if (cleanContactRef != null) {
            val refPrefix = if (isRussian) "Контакт" else "Ref"
            add("$refPrefix: $cleanContactRef")
        }
    }
    val composedBody = buildString {
        if (headerParts.isNotEmpty()) {
            append("> ").append(headerParts.joinToString(" · "))
            if (cleanBody.isNotEmpty()) {
                append("\n\n")
            }
        }
        if (cleanBody.isNotEmpty()) {
            append(cleanBody)
        } else if (parsedTags.isNotEmpty()) {
            if (isNotEmpty()) {
                append("\n\n")
            }
            append(parsedTags.joinToString(" ") { "#$it" })
        }
    }
    return IncomingNoteDraft(
        title = cleanTitle,
        body = composedBody,
        tags = parsedTags,
    )
}

internal fun isBlankOrphanDraft(
    openedAsNewDraft: Boolean,
    persistedNoteId: Long,
    title: String,
    body: String,
    tags: List<String>,
    attachmentsCount: Int,
    hasPendingAttachment: Boolean,
    isLocked: Boolean,
    hasEncryptedPayload: Boolean,
): Boolean =
    openedAsNewDraft &&
        persistedNoteId > 0L &&
        !isLocked &&
        !hasEncryptedPayload &&
        title.isBlank() &&
        body.isBlank() &&
        tags.isEmpty() &&
        attachmentsCount <= 0 &&
        !hasPendingAttachment

internal fun sanitizeOutgoingInteropParam(
    raw: String?,
    maxChars: Int = MAX_INCOMING_TITLE_LENGTH,
    maxEncodedChars: Int = MAX_OUTGOING_CALENDAR_TITLE_ENCODED_CHARS,
    allowMultiline: Boolean = false,
): String? {
    if (maxChars <= 0 || maxEncodedChars <= 0) return null
    val cleaned = sanitizeIncomingExtra(
        raw = raw,
        maxLength = maxChars,
        allowMultiline = allowMultiline,
    ) ?: return null
    val out = StringBuilder(cleaned.length)
    var encodedUsed = 0
    var i = 0
    while (i < cleaned.length) {
        val ch = cleaned[i]
        if (Character.isHighSurrogate(ch) && i + 1 < cleaned.length && Character.isLowSurrogate(cleaned[i + 1])) {
            if (encodedUsed + 12 > maxEncodedChars) break
            out.append(ch)
            out.append(cleaned[i + 1])
            encodedUsed += 12
            i += 2
        } else {
            val cost = urlEncodedCharCost(ch)
            if (encodedUsed + cost > maxEncodedChars) break
            out.append(ch)
            encodedUsed += cost
            i++
        }
    }
    return out.toString().trimEnd().takeIf { it.isNotEmpty() }
}

private fun urlEncodedCharCost(ch: Char): Int {
    val code = ch.code
    return when {
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
            ch == '-' || ch == '_' || ch == '.' || ch == '*' -> 1
        code <= 0x7F -> 3
        code <= 0x7FF -> 6
        else -> 9
    }
}

@Immutable
private data class PendingQuickVoiceAttachment(
    val sessionKey: String,
    val relativePath: String,
    val sizeBytes: Long,
    val durationMillis: Long,
)

internal fun isNotesListEmptyStateCtaVisible(
    activeTab: PharosNotesTab,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    displayedNotesCount: Int,
    isLoading: Boolean,
): Boolean =
    activeTab == PharosNotesTab.NOTES &&
        !isLoading &&
        displayedNotesCount == 0 &&
        filterMode == NoteFilterMode.ALL &&
        searchQuery.isBlank() &&
        selectedTag == null

internal fun shouldShowCreateFab(
    activeTab: PharosNotesTab,
    filterMode: NoteFilterMode,
    searchQuery: String,
    selectedTag: String?,
    displayedNotesCount: Int,
    notebooksCount: Int,
    isLoading: Boolean,
    isSelectionMode: Boolean = false,
): Boolean {
    if (isSelectionMode) return false
    return when (activeTab) {
        PharosNotesTab.NOTES -> {
            if (filterMode == NoteFilterMode.TRASH) return false
            val emptyCreateCtaVisible = isNotesListEmptyStateCtaVisible(
                activeTab = activeTab,
                filterMode = filterMode,
                searchQuery = searchQuery,
                selectedTag = selectedTag,
                displayedNotesCount = displayedNotesCount,
                isLoading = isLoading,
            )
            val loadingEmptyAll = isLoading &&
                displayedNotesCount == 0 &&
                filterMode == NoteFilterMode.ALL &&
                searchQuery.isBlank() &&
                selectedTag == null
            !emptyCreateCtaVisible && !loadingEmptyAll
        }
        PharosNotesTab.NOTEBOOKS -> notebooksCount > 0
        PharosNotesTab.ARCHIVE, PharosNotesTab.SETTINGS -> false
    }
}

@Composable
private fun rememberNavIsRussian(): Boolean {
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

private enum class NotesPassphraseDialogMode {
    EXPORT_VAULT,
    IMPORT_VAULT,
    SYNC,
}

@Immutable
private data class NoteEditorOverlayState(
    val sessionKey: String,
    val note: NoteItem,
    val plaintext: String,
)

@Immutable
private data class GraphOverlayState(
    val focusNoteId: Long?,
)

private enum class CleartextExportKind(val label: String) {
    ZIP(".zip"),
    MARKDOWN(".md"),
    PLAIN_TEXT(".txt"),
    HTML(".html"),
    PDF(".pdf"),
}

private fun NoteExportFormat.toCleartextExportKind(): CleartextExportKind = when (this) {
    NoteExportFormat.MARKDOWN -> CleartextExportKind.MARKDOWN
    NoteExportFormat.PLAIN_TEXT -> CleartextExportKind.PLAIN_TEXT
    NoteExportFormat.HTML -> CleartextExportKind.HTML
    NoteExportFormat.PDF -> CleartextExportKind.PDF
}

private fun navLocalized(ru: String, en: String): String =
    if (Locale.getDefault().language == "ru") ru else en

private fun extractPhoneCandidate(title: String, body: String, tags: List<String>): String? {
    val sources = listOf(title, body, tags.joinToString(" "))
    for (source in sources) {
        for (result in PHONE_CANDIDATE_REGEX.findAll(source)) {
            val match = sanitizeIncomingExtra(
                raw = result.value,
                maxLength = MAX_OUTGOING_CONTACT_PHONE_CHARS,
                allowMultiline = false,
            ) ?: continue
            if (ISO_DATE_ONLY_REGEX.matches(match)) continue
            val digitCount = match.count { it.isDigit() }
            if (digitCount in 7..15) {
                return match
            }
        }
    }
    return null
}

private fun buildNoteMessageExcerpt(title: String, body: String): String {
    val cleanTitle = sanitizeIncomingExtra(
        raw = title,
        maxLength = MAX_SMS_EXCERPT_CHARS,
        allowMultiline = false,
    ).orEmpty()
    val cleanBody = sanitizeIncomingExtra(
        raw = body,
        maxLength = MAX_SMS_EXCERPT_CHARS * 2,
        allowMultiline = false,
    ).orEmpty()
    val combined = when {
        cleanTitle.isNotEmpty() && cleanBody.isNotEmpty() -> "$cleanTitle — $cleanBody"
        cleanTitle.isNotEmpty() -> cleanTitle
        else -> cleanBody
    }
    if (combined.length <= MAX_SMS_EXCERPT_CHARS) {
        return combined
    }
    val truncated = sanitizeIncomingExtra(
        raw = combined,
        maxLength = MAX_SMS_EXCERPT_CHARS - 1,
        allowMultiline = false,
    ).orEmpty()
    return if (truncated.isEmpty()) "" else "$truncated…"
}

private fun cloudSignInUnavailableMessage(isOfflineFlavor: Boolean): String = if (isOfflineFlavor) {
    navLocalized(
        ru = "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup.",
    )
} else {
    navLocalized(
        ru = "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault.",
        en = "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup.",
    )
}

private fun formatZipExportSummary(
    exportedCount: Int,
    skippedLockedCount: Int,
    cappedSkippedCount: Int,
): String {
    if (exportedCount == 0 && skippedLockedCount > 0) {
        return navLocalized(
            ru = "Нет открытых заметок для ZIP (защищённых: $skippedLockedCount). Используйте копию .phvault.",
            en = "No unlocked notes to export to ZIP ($skippedLockedCount locked). Use a .phvault backup.",
        )
    }
    return if (Locale.getDefault().language == "ru") {
        buildString {
            append("Экспортировано заметок в ZIP: ").append(exportedCount)
            if (skippedLockedCount > 0) {
                append(", пропущено защищённых: ").append(skippedLockedCount)
            }
            if (cappedSkippedCount > 0) {
                append(", сверх лимита архива: ").append(cappedSkippedCount)
            }
        }
    } else {
        buildString {
            append("Exported ").append(exportedCount).append(" notes to ZIP")
            if (skippedLockedCount > 0) {
                append(", skipped ").append(skippedLockedCount).append(" locked")
            }
            if (cappedSkippedCount > 0) {
                append(", ").append(cappedSkippedCount).append(" over archive limit")
            }
        }
    }
}

private fun formatVaultExportSummary(
    exportedNotesCount: Int,
    lockedNotesCount: Int,
    notebooksCount: Int,
): String = if (Locale.getDefault().language == "ru") {
    buildString {
        append("Зашифрованная копия сохранена: заметок ").append(exportedNotesCount)
        if (notebooksCount > 0) {
            append(", блокнотов ").append(notebooksCount)
        }
        if (lockedNotesCount > 0) {
            append(" (защищённых: ").append(lockedNotesCount).append(')')
        }
    }
} else {
    buildString {
        append("Encrypted backup saved: ").append(exportedNotesCount).append(" notes")
        if (notebooksCount > 0) {
            append(", ").append(notebooksCount).append(" notebooks")
        }
        if (lockedNotesCount > 0) {
            append(" (").append(lockedNotesCount).append(" locked)")
        }
    }
}

private val LEGACY_VAULT_SAVED_RU = Regex("""Резервная копия сохранена \(объектов: (\d+)\)""")
private val LEGACY_VAULT_SAVED_EN = Regex("""Encrypted backup saved \((\d+) items\)""")
private val LEGACY_VAULT_RESTORED_RU = Regex("""Восстановлено объектов: (\d+)""")
private val LEGACY_VAULT_RESTORED_EN = Regex("""Restored (\d+) items""")
private val LEGACY_SYNC_CONFLICTS_RU = Regex("""Синхронизация завершена \(объектов: (\d+), конфликтов: (\d+)\)""")
private val LEGACY_SYNC_CONFLICTS_EN = Regex("""Sync completed \((\d+) items, (\d+) conflicts\)""")
private val LEGACY_SYNC_OK_RU = Regex("""Синхронизация завершена \(объектов: (\d+)\)""")
private val LEGACY_SYNC_OK_EN = Regex("""Sync completed \((\d+) items\)""")
private val LEGACY_JARGON_TERM_REGEX = Regex(
    """\b(SAF|OAuth|E2EE|PBKDF2|AES-256-GCM|WebDAV)\b""",
    RegexOption.IGNORE_CASE,
)

private fun humanizeNotesMessage(raw: String, isOfflineFlavor: Boolean): String {
    if (raw.contains("в этой сборке", ignoreCase = true) ||
        raw.contains("in this build", ignoreCase = true)
    ) {
        return cloudSignInUnavailableMessage(isOfflineFlavor)
    }
    LEGACY_VAULT_SAVED_RU.matchEntire(raw)?.let { m ->
        return "Зашифрованная копия сохранена (записей: ${m.groupValues[1]})"
    }
    LEGACY_VAULT_SAVED_EN.matchEntire(raw)?.let { m ->
        return "Encrypted backup saved (${m.groupValues[1]} entries)"
    }
    LEGACY_VAULT_RESTORED_RU.matchEntire(raw)?.let { m ->
        return "Восстановлено записей: ${m.groupValues[1]}"
    }
    LEGACY_VAULT_RESTORED_EN.matchEntire(raw)?.let { m ->
        return "Restored ${m.groupValues[1]} entries"
    }
    LEGACY_SYNC_CONFLICTS_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]}, конфликтов: ${m.groupValues[2]})"
    }
    LEGACY_SYNC_CONFLICTS_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries, ${m.groupValues[2]} conflicts)"
    }
    LEGACY_SYNC_OK_RU.matchEntire(raw)?.let { m ->
        return "Синхронизация завершена (записей: ${m.groupValues[1]})"
    }
    LEGACY_SYNC_OK_EN.matchEntire(raw)?.let { m ->
        return "Sync completed (${m.groupValues[1]} entries)"
    }
    return raw
        .replace("снимка синхронизации", "копии синхронизации", ignoreCase = true)
        .replace("снимок синхронизации", "копию синхронизации", ignoreCase = true)
        .replace("снимок", "копия", ignoreCase = true)
        .replace("sync snapshot", "sync copy", ignoreCase = true)
        .replace(LEGACY_JARGON_TERM_REGEX) { match ->
            when (match.value.uppercase(Locale.ROOT)) {
                "SAF" -> navLocalized("локальная папка", "local folder")
                "OAUTH" -> navLocalized("вход в облако", "cloud sign-in")
                "WEBDAV" -> navLocalized("сервер синхронизации", "sync server")
                "E2EE", "AES-256-GCM" -> navLocalized("шифрование", "encryption")
                "PBKDF2" -> navLocalized("пароль", "passphrase")
                else -> match.value
            }
        }
}

private data class NotebookColorOption(
    val colorArgb: Int,
    val labelRes: Int,
)

private val NotebookColorOptions = listOf(
    NotebookColorOption(0xFF9C580C.toInt(), R.string.notes_editor_color_amber),
    NotebookColorOption(0xFF1D5BD6.toInt(), R.string.notes_editor_color_cobalt),
    NotebookColorOption(0xFF0B7550.toInt(), R.string.notes_editor_color_emerald),
    NotebookColorOption(0xFF0B7A8C.toInt(), R.string.notes_editor_color_teal),
    NotebookColorOption(0xFF6B3FA0.toInt(), R.string.notes_editor_color_plum),
    NotebookColorOption(0xFF475569.toInt(), R.string.notes_editor_color_slate),
    NotebookColorOption(0xFFB44332.toInt(), R.string.notes_notebooks_color_terracotta),
    NotebookColorOption(0xFF4D6B53.toInt(), R.string.notes_notebooks_color_sage),
)

@Composable
fun PharosNotesApp(
    viewModel: NotesViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics = rememberPharosHaptics(enabled = hapticsEnabled),
    pendingDeepLink: PharosDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
) {
    val legacyEvent = remember(pendingDeepLink) {
        pendingDeepLink?.let { DeepLinkEvent.next(it) }
    }
    PharosNotesAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = legacyEvent,
        onDeepLinkConsumed = { onDeepLinkConsumed() },
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange,
    )
}

@Composable
fun PharosNotesApp(
    viewModel: NotesViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics = rememberPharosHaptics(enabled = hapticsEnabled),
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>?,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
) {
    PharosNotesAppImpl(
        viewModel = viewModel,
        themeMode = themeMode,
        onThemeModeChange = onThemeModeChange,
        dynamicColor = dynamicColor,
        onDynamicColorChange = onDynamicColorChange,
        hapticsEnabled = hapticsEnabled,
        onHapticsEnabledChange = onHapticsEnabledChange,
        haptics = haptics,
        deepLinkEvent = deepLinkEvent,
        onDeepLinkConsumed = onDeepLinkConsumed,
        screenProtectionEnabled = screenProtectionEnabled,
        onScreenProtectionChange = onScreenProtectionChange,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PharosNotesAppImpl(
    viewModel: NotesViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    haptics: PharosHaptics,
    deepLinkEvent: DeepLinkEvent<PharosDeepLink>? = null,
    onDeepLinkConsumed: (Long) -> Unit = {},
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext ?: context }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val displayedNotes by viewModel.displayedNotes.collectAsStateWithLifecycle()
    val noteCountsByNotebook by viewModel.noteCountsByNotebook.collectAsStateWithLifecycle()
    val linkColorState by viewModel.linkColorState.collectAsStateWithLifecycle()
    val useMasonryGrid by viewModel.useMasonryGrid.collectAsStateWithLifecycle()
    val syncSetupState by viewModel.syncSetupState.collectAsStateWithLifecycle()
    val auditEntries by viewModel.auditEntries.collectAsStateWithLifecycle()
    val isOfflineFlavor = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val updatePreferences = remember(appContext) { UpdatePreferences(appContext) }
    val updateChecker = remember(appContext, isOfflineFlavor) {
        GitHubReleaseUpdateChecker(
            repoName = PHAROS_NOTES_REPO_NAME,
            currentVersion = BuildConfig.VERSION_NAME,
            isOfflineEdition = isOfflineFlavor,
            auditLogger = PersistentNetworkAudit.getOrCreate(appContext),
        )
    }
    var updateIntervalDays by remember(updatePreferences) {
        mutableIntStateOf(updatePreferences.getIntervalDays())
    }
    var updateLastCheckedMillis by remember(updatePreferences) {
        mutableLongStateOf(updatePreferences.getLastCheckEpochMs())
    }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var pendingUpdateRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    var showEditor by rememberSaveable { mutableStateOf(false) }
    var editorOpenedAsNewDraft by rememberSaveable { mutableStateOf(false) }
    var editingNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingNote by remember { mutableStateOf<NoteItem?>(null) }
    var editorPlaintext by remember { mutableStateOf("") }
    var latestEditorNote by remember { mutableStateOf<NoteItem?>(null) }
    var latestEditorPlaintext by remember { mutableStateOf("") }
    var suppressOrphanDraftDeleteNotice by remember { mutableStateOf(false) }

    var showTemplatesSheet by rememberSaveable { mutableStateOf(false) }
    var showMarkdownCheatSheet by rememberSaveable { mutableStateOf(false) }
    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var previewAttachment by remember { mutableStateOf<NoteAttachment?>(null) }
    var showGraph by rememberSaveable { mutableStateOf(false) }
    var graphFocusNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var showVaultBackupDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudSync by rememberSaveable { mutableStateOf(false) }
    var showAuditLog by rememberSaveable { mutableStateOf(false) }
    var isSpeedDialExpanded by rememberSaveable { mutableStateOf(false) }
    var showQuickVoiceLegalDialog by rememberSaveable { mutableStateOf(false) }
    var showQuickVoiceSheet by rememberSaveable { mutableStateOf(false) }
    var pendingQuickVoiceAttachment by remember { mutableStateOf<PendingQuickVoiceAttachment?>(null) }
    val isRu = rememberNavIsRussian()
    val voiceNoteDefaultTitle = stringResource(R.string.notes_voice_title)

    var pendingCleartextExportKindName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportNote by remember { mutableStateOf<NoteItem?>(null) }
    var pendingExportPlaintext by remember { mutableStateOf("") }
    var pendingVaultUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var passphraseDialogModeName by rememberSaveable { mutableStateOf<String?>(null) }
    var syncAfterPassphrase by rememberSaveable { mutableStateOf(false) }
    var syncPassphrase by remember { mutableStateOf<CharArray?>(null) }
    var lastHandledDeepLinkId by rememberSaveable { mutableStateOf(-1L) }

    val activeEditingNote = editingNote ?: if (showEditor) {
        uiState.activeDraft?.takeIf { !it.isLocked && !it.hasEncryptedPayload }
            ?: editingNoteId?.let { targetId ->
                uiState.allNonTrashedNotes.firstOrNull {
                    it.id == targetId && !it.isLocked && !it.hasEncryptedPayload
                }
            }
    } else {
        null
    }
    val activeEditorPlaintext = if (editingNote != null) {
        editorPlaintext
    } else {
        activeEditingNote?.contentMarkdown.orEmpty()
    }
    val editorOverlayState = if (showEditor && activeEditingNote != null) {
        val sessionKey = activeEditingNote.uid.trim().ifBlank {
            uiState.editorSessionKey.orEmpty()
        }
        NoteEditorOverlayState(
            sessionKey = sessionKey,
            note = activeEditingNote,
            plaintext = activeEditorPlaintext,
        )
    } else {
        null
    }
    val graphOverlayState = if (showGraph) GraphOverlayState(graphFocusNoteId) else null
    LaunchedEffect(showGraph, graphFocusNoteId) {
        viewModel.setGraphFocusNoteId(if (showGraph) graphFocusNoteId else null)
    }
    val passphraseDialogMode = passphraseDialogModeName?.let { name ->
        NotesPassphraseDialogMode.entries.firstOrNull { it.name == name }
    }
    val pendingVaultUri = pendingVaultUriString?.let { raw ->
        runCatching { Uri.parse(raw) }.getOrNull()
    }
    val pendingCleartextExportKind = pendingCleartextExportKindName?.let { name ->
        CleartextExportKind.entries.firstOrNull { it.name == name }
    }

    val latestAllNotes by rememberUpdatedState(uiState.allNonTrashedNotes)
    val latestLockedNotes by rememberUpdatedState(uiState.lockedNotes)
    val latestOnDeepLinkConsumed by rememberUpdatedState(onDeepLinkConsumed)
    val latestIsRu by rememberUpdatedState(isRu)

    DisposableEffect(Unit) {
        onDispose {
            syncPassphrase?.let(LockedNoteCrypto::wipeChars)
            syncPassphrase = null
            pendingExportNote = null
            pendingExportPlaintext = ""
            pendingQuickVoiceAttachment?.let { pending ->
                viewModel.releaseAttachmentUsage(pending.relativePath)
                pendingQuickVoiceAttachment = null
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var hasAudioPermission by remember(context) {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val currentEditingNoteState by rememberUpdatedState(editingNote)
    val currentPendingExportNoteState by rememberUpdatedState(pendingExportNote)
    DisposableEffect(lifecycleOwner, context, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasAudioPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    viewModel.refreshArcaStatus()
                }
                Lifecycle.Event.ON_STOP -> {
                    viewModel.clearAllUnlockedSessions()
                    val active = currentEditingNoteState
                    if (active?.isLocked == true || active?.hasEncryptedPayload == true) {
                        editorPlaintext = ""
                        latestEditorPlaintext = ""
                        editingNote = null
                        latestEditorNote = null
                        showEditor = false
                        editorOpenedAsNewDraft = false
                        editingNoteId = null
                    }
                    val pendingExport = currentPendingExportNoteState
                    if (pendingExport?.isLocked == true || pendingExport?.hasEncryptedPayload == true) {
                        pendingExportPlaintext = ""
                        pendingExportNote = null
                        pendingCleartextExportKindName = null
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasAudioPermission = granted
    }
    val currentEditingNoteId = uiState.persistedNoteId.takeIf {
        it > 0L && uiState.editorSessionKey == activeEditingNote?.uid
    } ?: activeEditingNote?.id ?: 0L
    val latestEditingNoteId by rememberUpdatedState(currentEditingNoteId)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val noteId = latestEditingNoteId
        if (uri != null && noteId > 0L) {
            viewModel.attachPhotoFromUri(noteId, uri)
        }
    }
    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val snapshot = latestAllNotes
        val appContext = context.applicationContext ?: context
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val zipResult = NoteExportEngine.exportZipWithStats(snapshot)
                    SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                        zipResult.bytes
                    }
                    zipResult
                }
            }
            result.onSuccess { zipResult ->
                snackbarHostState.showSnackbar(
                    formatZipExportSummary(
                        exportedCount = zipResult.exportedCount,
                        skippedLockedCount = zipResult.skippedLockedCount + zipResult.skippedEncryptedCount,
                        cappedSkippedCount = zipResult.skippedOverLimitCount,
                    )
                )
            }.onFailure {
                snackbarHostState.showSnackbar(
                    navLocalized(
                        ru = "Не удалось экспортировать заметки в ZIP",
                        en = "Failed to export notes to ZIP",
                    )
                )
            }
        }
    }
    val exportNoteMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.MARKDOWN)
        }
    }
    val exportNoteTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.PLAIN_TEXT)
        }
    }
    val exportNoteHtmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.HTML)
        }
    }
    val exportNotePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        val note = pendingExportNote
        val plaintext = pendingExportPlaintext
        pendingExportNote = null
        pendingExportPlaintext = ""
        if (uri != null && note != null) {
            viewModel.exportNoteToUri(uri, note, plaintext, NoteExportFormat.PDF)
        }
    }
    val exportVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) {
            pendingVaultUriString = uri.toString()
            passphraseDialogModeName = NotesPassphraseDialogMode.EXPORT_VAULT.name
        }
    }
    val importVaultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingVaultUriString = uri.toString()
            passphraseDialogModeName = NotesPassphraseDialogMode.IMPORT_VAULT.name
        }
    }
    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            viewModel.saveSafFolder(uri)
        }
    }

    val editorRevisionsFlow = remember(currentEditingNoteId) {
        if (currentEditingNoteId > 0L) {
            viewModel.observeRevisions(currentEditingNoteId)
        } else {
            flowOf(emptyList())
        }
    }
    val editorAttachmentsFlow = remember(currentEditingNoteId) {
        if (currentEditingNoteId > 0L) {
            viewModel.observeAttachments(currentEditingNoteId)
        } else {
            flowOf(emptyList())
        }
    }
    val editorRevisions by editorRevisionsFlow.collectAsStateWithLifecycle(emptyList())
    val editorAttachments by editorAttachmentsFlow.collectAsStateWithLifecycle(emptyList())

    var pendingUnlockNoteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var unlockErrorRes by rememberSaveable { mutableStateOf<Int?>(null) }
    var isUnlocking by remember { mutableStateOf(false) }

    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    var showNotebookDialog by rememberSaveable { mutableStateOf(false) }
    var editingNotebookId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pendingDeleteNotebookId by rememberSaveable { mutableStateOf<Long?>(null) }

    val pendingUnlockNote = pendingUnlockNoteId?.let { targetId ->
        uiState.allNonTrashedNotes.firstOrNull { it.id == targetId }
            ?: uiState.lockedNotes.firstOrNull { it.id == targetId }
    }
    val editingNotebook = editingNotebookId?.let { targetId ->
        uiState.notebooks.firstOrNull { it.id == targetId }
    }
    val pendingDeleteNotebook = pendingDeleteNotebookId?.let { targetId ->
        uiState.notebooks.firstOrNull { it.id == targetId }
    }

    LaunchedEffect(showEditor, editingNote, activeEditingNote, editingNoteId, uiState.isLoading) {
        if (showEditor && editingNote == null && activeEditingNote == null && !uiState.isLoading) {
            val targetId = editingNoteId
            val lockedMatch = targetId?.let { id ->
                uiState.allNonTrashedNotes.firstOrNull { it.id == id && (it.isLocked || it.hasEncryptedPayload) }
                    ?: uiState.lockedNotes.firstOrNull { it.id == id }
            }
            showEditor = false
            editorOpenedAsNewDraft = false
            editingNoteId = null
            if (lockedMatch != null) {
                unlockErrorRes = null
                pendingUnlockNoteId = lockedMatch.id
            }
        }
    }

    LaunchedEffect(uiState.pendingSnackbarMessage) {
        val rawMessage = uiState.pendingSnackbarMessage ?: return@LaunchedEffect
        if (suppressOrphanDraftDeleteNotice &&
            (rawMessage == "Заметка удалена навсегда" || rawMessage == "Note permanently deleted")
        ) {
            suppressOrphanDraftDeleteNotice = false
            viewModel.clearSnackbar()
            return@LaunchedEffect
        }
        snackbarHostState.showSnackbar(humanizeNotesMessage(rawMessage, isOfflineFlavor))
        viewModel.clearSnackbar()
    }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (isOfflineFlavor) R.string.edition_offline else R.string.edition_standard
    )
    val linkCopiedMessage = stringResource(R.string.notes_snackbar_link_copied)
    val copiedMessage = stringResource(R.string.notes_snackbar_copied)
    val calendarUnavailableMessage = stringResource(R.string.notes_interop_calendar_unavailable)
    val messagesUnavailableMessage = stringResource(R.string.notes_interop_messages_unavailable)
    val contactsUnavailableMessage = stringResource(R.string.notes_interop_contacts_unavailable)
    val filesUnavailableMessage = stringResource(R.string.notes_interop_files_unavailable)

    val showNotice: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }
    val openLinkWithFallback: (String) -> Unit = { url ->
        if (!openExternalUrl(context, url)) {
            showNotice(linkCopiedMessage)
        }
    }

    val updateUpToDateMsg = navLocalized(
        ru = "Установлена актуальная версия",
        en = "You're up to date",
    )
    val updateOfflineDisabledMsg = navLocalized(
        ru = "Проверка обновлений отключена в офлайн-версии",
        en = "Update checks are disabled in the offline edition",
    )
    val updateCheckFailedMsg = navLocalized(
        ru = "Не удалось проверить обновления. Попробуйте позже.",
        en = "Could not check for updates. Please try again later.",
    )
    val updateSkippedMsg = navLocalized(
        ru = "Проверка обновлений пропущена по расписанию",
        en = "Update check skipped by schedule",
    )
    val updateInvalidUrlMsg = navLocalized(
        ru = "Недопустимая ссылка на релиз",
        en = "Invalid release link",
    )
    val handleUpdateOutcome: (UpdateCheckOutcome, Boolean) -> Unit = { outcome, force ->
        updateLastCheckedMillis = updatePreferences.getLastCheckEpochMs()
        when (outcome) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                val release = outcome.release
                val versionLabel = release.versionName.ifBlank { release.tagName }
                updateStatusMessage = navLocalized(
                    ru = "Доступно обновление: $versionLabel",
                    en = "Update available: $versionLabel",
                )
                val isDismissed = release.tagName == updatePreferences.getDismissedTag()
                if (force || !isDismissed) {
                    pendingUpdateRelease = release
                }
            }

            is UpdateCheckOutcome.UpToDate -> {
                updateStatusMessage = updateUpToDateMsg
                if (force) {
                    showNotice(updateUpToDateMsg)
                }
            }

            is UpdateCheckOutcome.SkippedInterval -> {
                if (force) {
                    updateStatusMessage = updateSkippedMsg
                }
            }

            is UpdateCheckOutcome.DisabledInOfflineEdition -> {
                updateStatusMessage = updateOfflineDisabledMsg
            }

            is UpdateCheckOutcome.Failure -> {
                if (force) {
                    updateStatusMessage = updateCheckFailedMsg
                    showNotice(updateCheckFailedMsg)
                }
            }
        }
    }
    val latestHandleUpdateOutcome by rememberUpdatedState(handleUpdateOutcome)

    LaunchedEffect(Unit) {
        if (!isOfflineFlavor) {
            isCheckingUpdate = true
            try {
                val outcome = withContext(Dispatchers.IO) {
                    updateChecker.checkIfScheduled(updatePreferences)
                }
                latestHandleUpdateOutcome(outcome, false)
            } finally {
                isCheckingUpdate = false
            }
        }
    }

    val notesLabel = stringResource(R.string.notes_tab_notes)
    val notebooksLabel = stringResource(R.string.notes_tab_notebooks)
    val archiveLabel = stringResource(R.string.notes_tab_archive)
    val settingsLabel = stringResource(R.string.notes_tab_settings)

    val navItems = remember(notesLabel, notebooksLabel, archiveLabel, settingsLabel) {
        listOf(
            PharosNavItem(
                id = PharosNotesTab.NOTES.name,
                label = notesLabel,
                icon = Icons.Rounded.Description,
            ),
            PharosNavItem(
                id = PharosNotesTab.NOTEBOOKS.name,
                label = notebooksLabel,
                icon = Icons.Rounded.Folder,
            ),
            PharosNavItem(
                id = PharosNotesTab.ARCHIVE.name,
                label = archiveLabel,
                icon = Icons.Rounded.Archive,
            ),
            PharosNavItem(
                id = PharosNotesTab.SETTINGS.name,
                label = settingsLabel,
                icon = Icons.Rounded.Settings,
            ),
        )
    }

    val flushCurrentEditorIfSafe: () -> Unit = {
        if (showEditor) {
            val current = latestEditorNote ?: activeEditingNote
            val plaintext = if (latestEditorNote != null) latestEditorPlaintext else activeEditorPlaintext
            if (current != null && !current.isLocked && !current.hasEncryptedPayload) {
                val hasContent = current.title.isNotBlank() || plaintext.isNotBlank()
                val baselineNote = editingNote
                val contentChanged = latestEditorNote != null && (
                    plaintext != current.contentMarkdown ||
                        (baselineNote != null && current.id == baselineNote.id && (
                            current.title != baselineNote.title ||
                                plaintext != editorPlaintext ||
                                current.tags != baselineNote.tags ||
                                current.notebookId != baselineNote.notebookId ||
                                current.colorArgb != baselineNote.colorArgb ||
                                current.isPinned != baselineNote.isPinned
                            ))
                    )
                if (hasContent && contentChanged) {
                    viewModel.saveNote(current, plaintext, createRevision = false)
                }
            }
        }
    }

    val closeEditorInternal: (Boolean) -> Unit = { discardBlankOrphan ->
        val closingNoteId = currentEditingNoteId
        val persistedSnapshot = if (closingNoteId > 0L) {
            uiState.allNonTrashedNotes.firstOrNull { it.id == closingNoteId }
        } else {
            null
        }
        val closingNote = latestEditorNote ?: persistedSnapshot ?: activeEditingNote
        val closingPlaintext = if (latestEditorNote != null) {
            latestEditorPlaintext
        } else {
            closingNote?.contentMarkdown.orEmpty()
        }
        val shouldDiscardOrphan = discardBlankOrphan && isBlankOrphanDraft(
            openedAsNewDraft = editorOpenedAsNewDraft,
            persistedNoteId = closingNoteId,
            title = closingNote?.title.orEmpty(),
            body = closingPlaintext,
            tags = closingNote?.tags.orEmpty(),
            attachmentsCount = editorAttachments.size,
            hasPendingAttachment = pendingQuickVoiceAttachment != null,
            isLocked = closingNote?.isLocked == true || persistedSnapshot?.isLocked == true,
            hasEncryptedPayload = closingNote?.hasEncryptedPayload == true ||
                persistedSnapshot?.hasEncryptedPayload == true,
        )
        viewModel.closeEditorSession(closingNoteId)
        if (shouldDiscardOrphan) {
            suppressOrphanDraftDeleteNotice = true
            viewModel.deleteNotePermanently(closingNoteId)
        }
        previewAttachment = null
        showMarkdownCheatSheet = false
        showQuickVoiceLegalDialog = false
        showQuickVoiceSheet = false
        pendingQuickVoiceAttachment?.let { pending ->
            viewModel.releaseAttachmentUsage(pending.relativePath)
            pendingQuickVoiceAttachment = null
        }
        showEditor = false
        editorOpenedAsNewDraft = false
        editingNoteId = null
        editingNote = null
        editorPlaintext = ""
        latestEditorNote = null
        latestEditorPlaintext = ""
    }
    val closeEditor: () -> Unit = { closeEditorInternal(true) }

    val clearUpperOverlays: () -> Unit = {
        isSpeedDialExpanded = false
        showAuditLog = false
        showCloudSync = false
        showHelpGuide = false
        showMarkdownCheatSheet = false
        previewAttachment = null
        pendingUpdateRelease = null
        showGraph = false
        graphFocusNoteId = null
        showTemplatesSheet = false
        showAboutSheet = false
        showVaultBackupDialog = false
        showNotebookDialog = false
        editingNotebookId = null
        pendingDeleteNotebookId = null
        pendingCleartextExportKindName = null
        pendingExportNote = null
        pendingExportPlaintext = ""
        pendingVaultUriString = null
        passphraseDialogModeName = null
        syncAfterPassphrase = false
        pendingUnlockNoteId = null
        unlockErrorRes = null
        isUnlocking = false
    }

    val clearAllOverlays: () -> Unit = {
        clearUpperOverlays()
        closeEditor()
    }

    val topBarTitle = when (uiState.activeTab) {
        PharosNotesTab.NOTES -> notesLabel
        PharosNotesTab.NOTEBOOKS -> notebooksLabel
        PharosNotesTab.ARCHIVE -> archiveLabel
        PharosNotesTab.SETTINGS -> settingsLabel
    }

    val showFab = shouldShowCreateFab(
        activeTab = uiState.activeTab,
        filterMode = uiState.filterMode,
        searchQuery = uiState.searchQuery,
        selectedTag = uiState.selectedTag,
        displayedNotesCount = displayedNotes.size,
        notebooksCount = uiState.notebooks.size,
        isLoading = uiState.isLoading,
        isSelectionMode = uiState.selectedNoteIds.isNotEmpty(),
    )

    LaunchedEffect(
        showFab,
        uiState.activeTab,
        showEditor,
        showGraph,
        showHelpGuide,
        showCloudSync,
        showAuditLog,
        showTemplatesSheet,
        showNotebookDialog,
    ) {
        if (!showFab ||
            showEditor ||
            showGraph ||
            showHelpGuide ||
            showCloudSync ||
            showAuditLog ||
            showTemplatesSheet ||
            showNotebookDialog
        ) {
            isSpeedDialExpanded = false
        }
    }

    LaunchedEffect(currentEditingNoteId, pendingQuickVoiceAttachment, showEditor, activeEditingNote?.uid) {
        val pending = pendingQuickVoiceAttachment ?: return@LaunchedEffect
        if (!showEditor) {
            viewModel.releaseAttachmentUsage(pending.relativePath)
            pendingQuickVoiceAttachment = null
            return@LaunchedEffect
        }
        val targetId = currentEditingNoteId
        if (targetId > 0L && activeEditingNote?.uid == pending.sessionKey) {
            pendingQuickVoiceAttachment = null
            viewModel.addVoiceMemoAttachment(
                noteId = targetId,
                relativePath = pending.relativePath,
                sizeBytes = pending.sizeBytes,
                durationMillis = pending.durationMillis,
            )
            viewModel.releaseAttachmentUsage(pending.relativePath)
        }
    }

    val defaultNotebookId = remember(uiState.notebooks, uiState.selectedNotebookId) {
        uiState.selectedNotebookId?.takeIf { id -> uiState.notebooks.any { it.id == id } }
            ?: uiState.notebooks.firstOrNull { it.isDefault }?.id
            ?: uiState.notebooks.firstOrNull()?.id
            ?: 0L
    }

    val openNewNoteEditor: (String, String, List<String>) -> Unit = { title, body, tags ->
        flushCurrentEditorIfSafe()
        val draftUid = viewModel.openNewNoteDraft(
            notebookId = defaultNotebookId,
            title = title,
            contentMarkdown = body,
            tags = tags,
        )
        val draft = NoteItem(
            id = 0L,
            uid = draftUid,
            notebookId = defaultNotebookId,
            title = title,
            contentMarkdown = body,
            tags = tags,
        )
        editorOpenedAsNewDraft = true
        editingNoteId = null
        editingNote = draft
        editorPlaintext = body
        latestEditorNote = draft
        latestEditorPlaintext = body
        showEditor = true
    }

    val openNoteForEditing: (NoteItem) -> Unit = { note ->
        val alreadyOpen = showEditor &&
            !note.isLocked &&
            !note.hasEncryptedPayload &&
            note.id > 0L &&
            currentEditingNoteId == note.id
        if (!alreadyOpen) {
            flushCurrentEditorIfSafe()
            if (note.isLocked || note.hasEncryptedPayload) {
                closeEditor()
                unlockErrorRes = null
                pendingUnlockNoteId = note.id
            } else {
                viewModel.openEditorSession(note)
                editorOpenedAsNewDraft = false
                editingNoteId = note.id.takeIf { it > 0L }
                editingNote = note
                editorPlaintext = note.contentMarkdown
                latestEditorNote = note
                latestEditorPlaintext = note.contentMarkdown
                showEditor = true
            }
        }
    }

    LaunchedEffect(deepLinkEvent?.id, uiState.isLoading) {
        val event = deepLinkEvent ?: return@LaunchedEffect
        if (event.id == lastHandledDeepLinkId) {
            latestOnDeepLinkConsumed(event.id)
            return@LaunchedEffect
        }
        if (uiState.isLoading) return@LaunchedEffect
        lastHandledDeepLinkId = event.id
        val safeLink = sanitizeNoteDeepLink(event.link)
        if (safeLink == null) {
            latestOnDeepLinkConsumed(event.id)
            return@LaunchedEffect
        }
        when (safeLink) {
            is PharosDeepLink.OpenNote -> {
                val targetUid = safeLink.noteUid
                val targetNumericId = parseNumericNoteIdFromUid(targetUid)
                val targetTitle = safeLink.title
                val allNotes = latestAllNotes
                val lockedNotes = latestLockedNotes
                val match = (if (targetNumericId != null) {
                    allNotes.firstOrNull { !it.isTrashed && it.id == targetNumericId }
                        ?: lockedNotes.firstOrNull { !it.isTrashed && it.id == targetNumericId }
                } else if (targetUid != null) {
                    allNotes.firstOrNull { !it.isTrashed && it.uid == targetUid }
                        ?: lockedNotes.firstOrNull { !it.isTrashed && it.uid == targetUid }
                } else {
                    null
                }) ?: if (targetTitle != null) {
                    allNotes.firstOrNull {
                        !it.isTrashed && it.title.trim().equals(targetTitle, ignoreCase = true)
                    } ?: lockedNotes.firstOrNull {
                        !it.isTrashed && it.title.trim().equals(targetTitle, ignoreCase = true)
                    }
                } else {
                    null
                }
                val alreadyEditingTarget = match != null &&
                    showEditor &&
                    !match.isLocked &&
                    !match.hasEncryptedPayload &&
                    match.id > 0L &&
                    currentEditingNoteId == match.id
                if (alreadyEditingTarget) {
                    clearUpperOverlays()
                } else {
                    flushCurrentEditorIfSafe()
                    clearAllOverlays()
                    viewModel.selectFilterMode(NoteFilterMode.ALL)
                    viewModel.selectNotebook(null)
                    viewModel.selectTag(null)
                    viewModel.onSearchQueryChange("")
                    viewModel.selectTab(PharosNotesTab.NOTES)
                    if (match != null) {
                        openNoteForEditing(match)
                    } else if (targetUid != null || targetTitle != null) {
                        showNotice(
                            if (latestIsRu) "Заметка не найдена" else "Note not found"
                        )
                    }
                }
            }

            is PharosDeepLink.CreateNote -> {
                flushCurrentEditorIfSafe()
                clearAllOverlays()
                viewModel.selectFilterMode(NoteFilterMode.ALL)
                viewModel.selectNotebook(null)
                viewModel.selectTag(null)
                viewModel.onSearchQueryChange("")
                viewModel.selectTab(PharosNotesTab.NOTES)
                val draft = buildIncomingNoteDraft(safeLink, isRussian = latestIsRu)
                if (draft.tags.isNotEmpty()) {
                    viewModel.ensureDefaultLinkTagColors(draft.tags)
                }
                openNewNoteEditor(
                    draft.title,
                    draft.body,
                    draft.tags,
                )
            }

            else -> Unit
        }
        latestOnDeepLinkConsumed(event.id)
    }

    val startQuickVoiceNote: () -> Unit = {
        isSpeedDialExpanded = false
        openNewNoteEditor(voiceNoteDefaultTitle, "", emptyList())
        if (!uiState.voiceRecordingLegalConsentAcknowledged) {
            showQuickVoiceLegalDialog = true
        } else {
            showQuickVoiceSheet = true
        }
    }

    val topOverlay = resolveNotesTopOverlay(
        showEditor = editorOverlayState != null,
        showGraph = showGraph,
        showHelpGuide = showHelpGuide,
        showCloudSync = showCloudSync,
        showAuditLog = showAuditLog,
    )
    val hasOverlayWithSnackbar = topOverlay != NotesTopOverlay.NONE
    BackHandler(
        enabled = topOverlay == NotesTopOverlay.NONE &&
            !(showFab && isSpeedDialExpanded) &&
            uiState.selectedNoteIds.isEmpty() &&
            uiState.activeTab != PharosNotesTab.NOTES
    ) {
        haptics.tick()
        val nextFilterMode = resolveTabTransitionFilterMode(
            targetTab = PharosNotesTab.NOTES,
            currentFilterMode = uiState.filterMode,
        )
        if (nextFilterMode != uiState.filterMode) {
            viewModel.selectFilterMode(nextFilterMode)
        }
        viewModel.selectTab(PharosNotesTab.NOTES)
    }
    BackHandler(
        enabled = topOverlay == NotesTopOverlay.NONE &&
            !(showFab && isSpeedDialExpanded) &&
            uiState.selectedNoteIds.isNotEmpty()
    ) {
        haptics.tick()
        viewModel.clearSelection()
    }
    BackHandler(enabled = showFab && isSpeedDialExpanded) {
        haptics.tick()
        isSpeedDialExpanded = false
    }
    Box(modifier = Modifier.fillMaxSize()) {
        PharosScaffold(
            topBar = {
                PharosTopBar(
                    title = topBarTitle,
                    showBottomHairline = true,
                    actions = {
                        if (uiState.activeTab == PharosNotesTab.NOTES) {
                            IconButton(
                                onClick = {
                                    haptics.tick()
                                    isSpeedDialExpanded = false
                                    showTemplatesSheet = true
                                },
                                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PostAdd,
                                    contentDescription = stringResource(R.string.notes_templates_title),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.tick()
                                    isSpeedDialExpanded = false
                                    graphFocusNoteId = null
                                    showGraph = true
                                },
                                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Hub,
                                    contentDescription = stringResource(R.string.notes_graph_title),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                if (showFab) {
                    NotesQuickCreateSpeedDial(
                        expanded = isSpeedDialExpanded,
                        isRu = isRu,
                        onToggleExpanded = {
                            haptics.tick()
                            isSpeedDialExpanded = !isSpeedDialExpanded
                        },
                        onCreateNote = {
                            haptics.tick()
                            isSpeedDialExpanded = false
                            openNewNoteEditor("", "", emptyList())
                        },
                        onCreateChecklist = {
                            haptics.tick()
                            isSpeedDialExpanded = false
                            openNewNoteEditor("", QUICK_CREATE_CHECKLIST_TEMPLATE, emptyList())
                        },
                        onCreateVoiceNote = {
                            haptics.tick()
                            startQuickVoiceNote()
                        },
                    )
                }
            },
            snackbarHost = {
                if (!hasOverlayWithSnackbar) {
                    SnackbarHost(hostState = snackbarHostState)
                }
            },
            navItems = navItems,
            selectedNavId = uiState.activeTab.name,
            onNavSelect = { id ->
                isSpeedDialExpanded = false
                val target = PharosNotesTab.entries.firstOrNull { it.name == id }
                    ?: return@PharosScaffold
                if (target != uiState.activeTab) {
                    haptics.tick()
                    val nextFilterMode = resolveTabTransitionFilterMode(
                        targetTab = target,
                        currentFilterMode = uiState.filterMode,
                    )
                    if (nextFilterMode != uiState.filterMode) {
                        viewModel.selectFilterMode(nextFilterMode)
                    }
                    viewModel.selectTab(target)
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                PharosTabContainer(
                    selectedTab = uiState.activeTab,
                    modifier = Modifier.fillMaxSize(),
                ) { tab ->
                    when (tab) {
                        PharosNotesTab.NOTES, PharosNotesTab.ARCHIVE -> {
                            NotesListScreen(
                                uiState = uiState,
                                displayedNotes = displayedNotes,
                                onSearchQueryChange = viewModel::onSearchQueryChange,
                                onSelectFilterMode = viewModel::selectFilterMode,
                                onSelectNotebook = viewModel::selectNotebook,
                                onSelectTag = viewModel::selectTag,
                                onSelectSortOrder = viewModel::selectSortOrder,
                                onNoteClick = openNoteForEditing,
                                onTogglePin = viewModel::togglePin,
                                onArchiveNote = { note ->
                                    if (note.isArchived) {
                                        viewModel.unarchiveNote(note.id)
                                    } else {
                                        viewModel.archiveNote(note.id)
                                    }
                                },
                                onTrashNote = { note -> viewModel.trashNote(note.id) },
                                onRestoreNote = { note -> viewModel.restoreNote(note.id) },
                                onDeletePermanently = { note -> viewModel.deleteNotePermanently(note.id) },
                                onToggleSelection = viewModel::toggleSelection,
                                onClearSelection = viewModel::clearSelection,
                                onBulkTrash = viewModel::bulkTrashSelected,
                                onCreateNote = { openNewNoteEditor("", "", emptyList()) },
                                useMasonryGrid = useMasonryGrid,
                                onToggleMasonryGrid = { viewModel.setUseMasonryGrid(!useMasonryGrid) },
                                onToggleChecklistLine = { noteId, lineIndex ->
                                    val targetNote = displayedNotes.firstOrNull { it.id == noteId }
                                        ?: uiState.allNonTrashedNotes.firstOrNull { it.id == noteId }
                                    if (targetNote != null) {
                                        viewModel.toggleChecklistLine(targetNote, lineIndex)
                                    }
                                },
                                onCreateNoteWithText = { extractedText ->
                                    openNewNoteEditor("", extractedText, emptyList())
                                },
                                openAttachmentsOnlyInArca = uiState.openAttachmentsOnlyInArca,
                            )
                        }

                        PharosNotesTab.NOTEBOOKS -> {
                            NotebooksTabContent(
                                notebooks = uiState.notebooks,
                                noteCounts = noteCountsByNotebook,
                                onSelectNotebook = { notebook ->
                                    haptics.tick()
                                    viewModel.selectNotebook(notebook.id)
                                    viewModel.selectFilterMode(NoteFilterMode.ALL)
                                    viewModel.selectTab(PharosNotesTab.NOTES)
                                },
                                onCreateNotebook = {
                                    haptics.tick()
                                    editingNotebookId = null
                                    showNotebookDialog = true
                                },
                                onEditNotebook = { notebook ->
                                    haptics.tick()
                                    editingNotebookId = notebook.id
                                    showNotebookDialog = true
                                },
                                onRequestDeleteNotebook = { notebook ->
                                    haptics.warning()
                                    pendingDeleteNotebookId = notebook.id
                                },
                            )
                        }

                        PharosNotesTab.SETTINGS -> {
                            NotesSettingsScreen(
                                editionLabel = editionLabel,
                                versionName = BuildConfig.VERSION_NAME,
                                isOfflineFlavor = isOfflineFlavor,
                                notesCount = uiState.activeNotes.size,
                                archivedCount = uiState.archivedNotes.size,
                                trashedCount = uiState.trashedNotes.size,
                                lockedCount = uiState.lockedNotes.size,
                                useMasonryGrid = useMasonryGrid,
                                onUseMasonryGridChange = { enabled ->
                                    haptics.tick()
                                    viewModel.setUseMasonryGrid(enabled)
                                },
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                dynamicColor = dynamicColor,
                                onDynamicColorChange = onDynamicColorChange,
                                hapticsEnabled = hapticsEnabled,
                                onHapticsEnabledChange = onHapticsEnabledChange,
                                screenProtectionEnabled = screenProtectionEnabled,
                                onScreenProtectionChange = onScreenProtectionChange,
                                openAttachmentsOnlyInArca = uiState.openAttachmentsOnlyInArca,
                                arcaStatus = uiState.arcaStatus,
                                onOpenAttachmentsOnlyInArcaChange = { enabled ->
                                    haptics.tick()
                                    viewModel.setOpenAttachmentsOnlyInArca(enabled)
                                },
                                onInstallArcaInSuite = {
                                    haptics.tick()
                                    ArcaSafeOpener.openInstallArcaInSuite(context)
                                },
                                onOpenGraph = {
                                    haptics.tick()
                                    graphFocusNoteId = null
                                    showGraph = true
                                },
                                onExportAllZip = {
                                    haptics.tick()
                                    pendingCleartextExportKindName = CleartextExportKind.ZIP.name
                                },
                                onEmptyTrash = {
                                    haptics.warning()
                                    viewModel.emptyTrash()
                                },
                                onOpenCloudSync = {
                                    haptics.tick()
                                    viewModel.refreshSyncState(
                                        passphraseConfigured = syncPassphrase?.isNotEmpty() == true,
                                    )
                                    showCloudSync = true
                                },
                                onOpenVaultBackup = {
                                    haptics.tick()
                                    showVaultBackupDialog = true
                                },
                                onOpenAuditLog = {
                                    haptics.tick()
                                    showAuditLog = true
                                },
                                onOpenDonation = {
                                    openLinkWithFallback(SupportLinks.DONATION_URL)
                                },
                                onOpenAbout = { showAboutSheet = true },
                                onOpenHelpGuide = { showHelpGuide = true },
                                onOpenMarkdownCheatSheet = { showMarkdownCheatSheet = true },
                                updateIntervalDays = updateIntervalDays,
                                updateLastCheckedMillis = updateLastCheckedMillis,
                                isCheckingUpdate = isCheckingUpdate,
                                updateStatusMessage = updateStatusMessage,
                                onUpdateIntervalChange = { days ->
                                    updatePreferences.setIntervalDays(days)
                                    updateIntervalDays = updatePreferences.getIntervalDays()
                                },
                                onCheckUpdateNow = {
                                    if (isOfflineFlavor) {
                                        updateStatusMessage = updateOfflineDisabledMsg
                                    } else if (!isCheckingUpdate) {
                                        scope.launch {
                                            isCheckingUpdate = true
                                            try {
                                                val outcome = withContext(Dispatchers.IO) {
                                                    val result = updateChecker.checkForUpdate()
                                                    if (result !is UpdateCheckOutcome.DisabledInOfflineEdition) {
                                                        updatePreferences.setLastCheckEpochMs(System.currentTimeMillis())
                                                    }
                                                    result
                                                }
                                                latestHandleUpdateOutcome(outcome, true)
                                            } finally {
                                                isCheckingUpdate = false
                                            }
                                        }
                                    }
                                },
                                onOpenReleasesPage = {
                                    openLinkWithFallback(PHAROS_NOTES_RELEASES_URL)
                                },
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showFab && isSpeedDialExpanded,
                    enter = fadeIn(
                        animationSpec = tween(
                            durationMillis = PharosMotion.OVERLAY_ENTER_MS,
                            easing = PharosMotion.standardEasing,
                        )
                    ),
                    exit = fadeOut(
                        animationSpec = tween(
                            durationMillis = PharosMotion.OVERLAY_EXIT_MS,
                            easing = PharosMotion.exitEasing,
                        )
                    ),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = SPEED_DIAL_SCRIM_ALPHA))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClickLabel = if (isRu) "Закрыть меню создания" else "Close create menu",
                                onClick = {
                                    haptics.tick()
                                    isSpeedDialExpanded = false
                                },
                            ),
                    )
                }
            }
        }

        PharosStateOverlayHost(
            targetState = editorOverlayState,
            contentKey = { it?.sessionKey },
        ) { editorState ->
            NoteEditorScreen(
                initialNote = editorState.note,
                initialPlaintext = editorState.plaintext,
                unlockedPassphrase = null,
                notebooks = uiState.notebooks,
                allNotes = uiState.allNonTrashedNotes,
                onSave = { note, plaintext, createRevision ->
                    latestEditorNote = note
                    latestEditorPlaintext = plaintext
                    viewModel.saveNote(note, plaintext, createRevision)
                },
                onLockNote = { noteId, passphrase ->
                    viewModel.lockNote(noteId, passphrase)
                    closeEditorInternal(false)
                },
                onUnlockRemoveLock = { noteId, passphrase ->
                    viewModel.removeLock(noteId, passphrase) { result ->
                        result.onSuccess { decryptedPlaintext ->
                            if (!showEditor) return@onSuccess
                            val currentNote = latestEditorNote?.takeIf { it.id == noteId }
                                ?: return@onSuccess
                            val unlocked = currentNote.copy(
                                isLocked = false,
                                hasEncryptedPayload = false,
                                contentMarkdown = decryptedPlaintext,
                            )
                            editingNote = unlocked
                            editorPlaintext = decryptedPlaintext
                            latestEditorNote = unlocked
                            latestEditorPlaintext = decryptedPlaintext
                        }
                    }
                },
                onTogglePin = viewModel::togglePin,
                onArchive = { note ->
                    if (note.isArchived) {
                        viewModel.unarchiveNote(note.id)
                    } else {
                        viewModel.archiveNote(note.id)
                    }
                    closeEditorInternal(false)
                },
                onTrash = { note ->
                    viewModel.trashNote(note.id)
                    closeEditorInternal(false)
                },
                onNavigateToWikilink = { targetTitle ->
                    val normalizedTarget = sanitizeIncomingExtra(
                        raw = targetTitle,
                        maxLength = MAX_INCOMING_TITLE_LENGTH,
                        allowMultiline = false,
                    ) ?: return@NoteEditorScreen
                    val existing = uiState.allNonTrashedNotes.firstOrNull { candidate ->
                        !candidate.isTrashed &&
                            candidate.title.trim().equals(normalizedTarget, ignoreCase = true)
                    }
                    if (existing != null) {
                        if (existing.id <= 0L || existing.id != currentEditingNoteId) {
                            openNoteForEditing(existing)
                        }
                    } else {
                        openNewNoteEditor(normalizedTarget, "", emptyList())
                    }
                },
                onDismiss = closeEditor,
                allTags = uiState.allTags,
                revisions = editorRevisions,
                attachments = editorAttachments,
                hasAudioPermission = hasAudioPermission,
                onRequestAudioPermission = {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                voiceRecordingLegalConsentAcknowledged = uiState.voiceRecordingLegalConsentAcknowledged,
                onAcknowledgeVoiceRecordingLegalConsent = viewModel::acknowledgeVoiceRecordingLegalConsent,
                onPickPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onSaveSketch = { relativePath, sizeBytes ->
                    val noteId = currentEditingNoteId
                    if (noteId > 0L) {
                        viewModel.addSketchAttachment(noteId, relativePath, sizeBytes)
                    }
                },
                onSaveVoiceMemo = { relativePath, sizeBytes, durationMillis ->
                    val noteId = currentEditingNoteId
                    if (noteId > 0L) {
                        viewModel.addVoiceMemoAttachment(noteId, relativePath, sizeBytes, durationMillis)
                    }
                },
                onDeleteAttachment = viewModel::deleteAttachment,
                onExportNote = { format ->
                    val targetNote = latestEditorNote ?: activeEditingNote
                    if (targetNote != null) {
                        pendingExportNote = targetNote
                        pendingExportPlaintext = latestEditorPlaintext
                        pendingCleartextExportKindName = format.toCleartextExportKind().name
                    }
                },
                onOpenBacklinks = {
                    graphFocusNoteId = (latestEditorNote ?: activeEditingNote)?.id?.takeIf { it > 0L }
                    showGraph = true
                },
                onOpenMarkdownCheatSheet = {
                    haptics.tick()
                    showMarkdownCheatSheet = true
                },
                onPreviewAttachment = { attachment ->
                    previewAttachment = attachment
                },
                onCreateCalendarEvent = { noteTitle ->
                    val safeTitle = sanitizeOutgoingInteropParam(
                        raw = noteTitle,
                        maxChars = MAX_INCOMING_TITLE_LENGTH,
                        maxEncodedChars = MAX_OUTGOING_CALENDAR_TITLE_ENCODED_CHARS,
                        allowMultiline = false,
                    )
                    val opened = PharosInteropRouter.createCalendarEvent(
                        context = context,
                        title = safeTitle,
                        epochDay = LocalDate.now().toEpochDay(),
                    )
                    if (!opened) {
                        showNotice(calendarUnavailableMessage)
                    }
                },
                onSendViaMessages = { noteTitle, noteBody ->
                    val excerpt = buildNoteMessageExcerpt(noteTitle, noteBody)
                    val safeBody = sanitizeOutgoingInteropParam(
                        raw = excerpt,
                        maxChars = MAX_SMS_EXCERPT_CHARS,
                        maxEncodedChars = MAX_OUTGOING_SMS_BODY_ENCODED_CHARS,
                        allowMultiline = false,
                    )
                    val opened = PharosInteropRouter.composeSms(
                        context = context,
                        body = safeBody,
                    )
                    if (!opened) {
                        showNotice(messagesUnavailableMessage)
                    }
                },
                onOpenOrCreateContact = { noteTitle, noteBody, noteTags ->
                    val safeName = sanitizeOutgoingInteropParam(
                        raw = noteTitle,
                        maxChars = MAX_INCOMING_TITLE_LENGTH,
                        maxEncodedChars = MAX_OUTGOING_CONTACT_NAME_ENCODED_CHARS,
                        allowMultiline = false,
                    )
                    val phone = extractPhoneCandidate(noteTitle, noteBody, noteTags)?.let { candidate ->
                        sanitizeOutgoingInteropParam(
                            raw = candidate,
                            maxChars = MAX_OUTGOING_CONTACT_PHONE_CHARS,
                            maxEncodedChars = MAX_OUTGOING_CONTACT_PHONE_ENCODED_CHARS,
                            allowMultiline = false,
                        )
                    }
                    val opened = PharosInteropRouter.openOrCreateContact(
                        context = context,
                        name = safeName,
                        phone = phone,
                    )
                    if (!opened) {
                        showNotice(contactsUnavailableMessage)
                    }
                },
                onOpenFiles = {
                    if (!PharosInteropRouter.openFilesPath(context)) {
                        showNotice(filesUnavailableMessage)
                    }
                },
                linkColorState = linkColorState,
                openAttachmentsOnlyInArca = uiState.openAttachmentsOnlyInArca,
                arcaStatus = uiState.arcaStatus,
                onInstallArcaInSuite = {
                    haptics.tick()
                    ArcaSafeOpener.openInstallArcaInSuite(context)
                },
                onUpdateAppearance = viewModel::updateNoteAppearance,
                onError = { message ->
                    scope.launch { snackbarHostState.showSnackbar(message) }
                },
            )
        }

        PharosStateOverlayHost(
            targetState = graphOverlayState,
            contentKey = { it?.focusNoteId },
        ) { graphState ->
            val focusNote = graphState.focusNoteId?.let { targetId ->
                uiState.allNonTrashedNotes.firstOrNull { it.id == targetId }
            }
            BackHandler(enabled = topOverlay == NotesTopOverlay.GRAPH) {
                showGraph = false
                graphFocusNoteId = null
            }
            BacklinksAndGraphScreen(
                notes = uiState.allNonTrashedNotes,
                focusNote = focusNote,
                notebooks = uiState.notebooks,
                linkColorState = linkColorState,
                onLinkColorModeChange = viewModel::setLinkColorMode,
                onSaveEdgeStyle = viewModel::setEdgeStyle,
                onResetEdgeStyle = viewModel::resetEdgeStyle,
                onSaveTagColor = viewModel::setTagLinkColor,
                onResetTagColor = viewModel::resetTagLinkColor,
                onOpenNote = { note ->
                    showGraph = false
                    graphFocusNoteId = null
                    openNoteForEditing(note)
                },
                onClose = {
                    showGraph = false
                    graphFocusNoteId = null
                },
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding()
                    .windowInsetsPadding(
                        WindowInsets.systemBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal)
                    ),
            )
        }

        PharosOverlayHost(visible = showHelpGuide) {
            BackHandler(enabled = topOverlay == NotesTopOverlay.HELP_GUIDE) { showHelpGuide = false }
            NotesHelpGuideScreen(
                onBack = { showHelpGuide = false },
            )
        }

        PharosOverlayHost(visible = showCloudSync) {
            BackHandler(enabled = topOverlay == NotesTopOverlay.CLOUD_SYNC) { showCloudSync = false }
            SyncSetupScreen(
                state = syncSetupState,
                onBack = { showCloudSync = false },
                onConnectGoogleDrive = {
                    haptics.tick()
                    scope.launch {
                        snackbarHostState.showSnackbar(cloudSignInUnavailableMessage(isOfflineFlavor))
                    }
                },
                onConnectYandexDisk = {
                    haptics.tick()
                    scope.launch {
                        snackbarHostState.showSnackbar(cloudSignInUnavailableMessage(isOfflineFlavor))
                    }
                },
                onOpenWebDavSetup = {
                    haptics.tick()
                    scope.launch {
                        snackbarHostState.showSnackbar(cloudSignInUnavailableMessage(isOfflineFlavor))
                    }
                },
                onPickSafFolder = {
                    haptics.tick()
                    safFolderLauncher.launch(null)
                },
                onDisconnect = {
                    haptics.warning()
                    syncPassphrase?.let(LockedNoteCrypto::wipeChars)
                    syncPassphrase = null
                    viewModel.disconnectSync()
                },
                onSyncNow = {
                    haptics.tick()
                    if (syncSetupState.activeProvider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
                        safFolderLauncher.launch(null)
                    } else {
                        val currentPassphrase = syncPassphrase
                        if (currentPassphrase == null || currentPassphrase.isEmpty()) {
                            syncAfterPassphrase = true
                            passphraseDialogModeName = NotesPassphraseDialogMode.SYNC.name
                        } else {
                            viewModel.syncNowWithSaf(currentPassphrase.copyOf())
                        }
                    }
                },
                onSetupPassphrase = {
                    haptics.tick()
                    syncAfterPassphrase = false
                    passphraseDialogModeName = NotesPassphraseDialogMode.SYNC.name
                },
                onToggleWifiOnly = viewModel::toggleWifiOnly,
                onToggleChargingOnly = viewModel::toggleChargingOnly,
                onOpenConflicts = {
                    haptics.tick()
                    viewModel.refreshSyncState(
                        passphraseConfigured = syncPassphrase?.isNotEmpty() == true,
                    )
                },
                onOpenAuditLog = {
                    haptics.tick()
                    showAuditLog = true
                },
            )
        }

        PharosOverlayHost(visible = showAuditLog) {
            BackHandler(enabled = topOverlay == NotesTopOverlay.AUDIT_LOG) { showAuditLog = false }
            NetworkAuditLogScreen(
                entries = auditEntries,
                onBack = { showAuditLog = false },
                onClearLog = viewModel::clearAuditLog,
            )
        }

        if (hasOverlayWithSnackbar) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }

    pendingUnlockNote?.let { lockedNote ->
        val displayTitle = lockedNote.title.ifBlank {
            stringResource(R.string.notes_list_untitled)
        }
        UnlockNoteDialog(
            noteTitle = displayTitle,
            isLoading = isUnlocking,
            errorRes = unlockErrorRes,
            onClearError = { unlockErrorRes = null },
            onSubmit = { passphraseChars ->
                if (isUnlocking) {
                    LockedNoteCrypto.wipeChars(passphraseChars)
                    return@UnlockNoteDialog
                }
                isUnlocking = true
                unlockErrorRes = null
                scope.launch {
                    val result = viewModel.unlockNoteContent(lockedNote.id, passphraseChars)
                    isUnlocking = false
                    result.onSuccess { decrypted ->
                        viewModel.openEditorSession(lockedNote)
                        editorOpenedAsNewDraft = false
                        pendingUnlockNoteId = null
                        editingNoteId = lockedNote.id.takeIf { it > 0L }
                        editingNote = lockedNote
                        editorPlaintext = decrypted
                        latestEditorNote = lockedNote
                        latestEditorPlaintext = decrypted
                        showEditor = true
                    }.onFailure { error ->
                        unlockErrorRes = if (error is DecryptionAuthException) {
                            R.string.notes_unlock_dialog_wrong_passphrase
                        } else {
                            R.string.notes_unlock_dialog_error
                        }
                    }
                }.invokeOnCompletion {
                    LockedNoteCrypto.wipeChars(passphraseChars)
                }
            },
            onDismiss = {
                if (!isUnlocking) {
                    pendingUnlockNoteId = null
                    unlockErrorRes = null
                }
            },
        )
    }

    if (showNotebookDialog) {
        NotebookEditorDialog(
            existing = editingNotebook,
            onSave = { name, colorArgb ->
                val target = editingNotebook
                if (target == null) {
                    viewModel.createNotebook(name, colorArgb)
                } else {
                    viewModel.updateNotebook(target.id, name, colorArgb)
                }
                showNotebookDialog = false
                editingNotebookId = null
            },
            onDismiss = {
                showNotebookDialog = false
                editingNotebookId = null
            },
        )
    }

    pendingDeleteNotebook?.let { notebook ->
        AlertDialog(
            onDismissRequest = { pendingDeleteNotebookId = null },
            title = { Text(text = stringResource(R.string.notes_notebooks_delete_confirm_title)) },
            text = {
                Text(text = stringResource(R.string.notes_notebooks_delete_confirm_body, notebook.name))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteNotebook(notebook.id)
                        pendingDeleteNotebookId = null
                    }
                ) {
                    Text(
                        text = stringResource(R.string.notes_notebooks_delete),
                        color = PharosTheme.colors.danger,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteNotebookId = null }) {
                    Text(text = stringResource(R.string.notes_notebooks_cancel))
                }
            },
        )
    }

    pendingCleartextExportKind?.let { kind ->
        val isZip = kind == CleartextExportKind.ZIP
        val lockedNotesInExport = if (isZip) {
            uiState.allNonTrashedNotes.count { it.isLocked || it.hasEncryptedPayload }
        } else {
            0
        }
        val targetNote = pendingExportNote
        val isLockedSingleNote = !isZip &&
            (targetNote?.isLocked == true || targetNote?.hasEncryptedPayload == true)
        CleartextExportConfirmDialog(
            kind = kind,
            lockedNotesSkippedCount = lockedNotesInExport,
            isLockedSingleNote = isLockedSingleNote,
            onConfirm = {
                pendingCleartextExportKindName = null
                if (isZip) {
                    exportZipLauncher.launch(DEFAULT_ZIP_FILENAME)
                } else if (targetNote != null) {
                    val stem = NoteExportEngine.sanitizeFileName(targetNote.title)
                    when (kind) {
                        CleartextExportKind.MARKDOWN -> exportNoteMdLauncher.launch("$stem.md")
                        CleartextExportKind.PLAIN_TEXT -> exportNoteTxtLauncher.launch("$stem.txt")
                        CleartextExportKind.HTML -> exportNoteHtmlLauncher.launch("$stem.html")
                        CleartextExportKind.PDF -> exportNotePdfLauncher.launch("$stem.pdf")
                        CleartextExportKind.ZIP -> Unit
                    }
                } else {
                    pendingExportNote = null
                    pendingExportPlaintext = ""
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            navLocalized(
                                ru = "Откройте заметку снова, чтобы выполнить экспорт",
                                en = "Reopen the note to export it",
                            )
                        )
                    }
                }
            },
            onDismiss = {
                pendingCleartextExportKindName = null
                if (!isZip) {
                    pendingExportNote = null
                    pendingExportPlaintext = ""
                }
            },
        )
    }

    if (showQuickVoiceLegalDialog && showEditor) {
        VoiceRecordingLegalDisclaimerDialog(
            onAcknowledge = {
                haptics.confirm()
                viewModel.acknowledgeVoiceRecordingLegalConsent()
                showQuickVoiceLegalDialog = false
                showQuickVoiceSheet = true
            },
            onDismiss = {
                haptics.tick()
                showQuickVoiceLegalDialog = false
            },
        )
    }

    if (showQuickVoiceSheet && showEditor) {
        ModalBottomSheet(
            onDismissRequest = { showQuickVoiceSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            VoiceMemoSheetContent(
                hasAudioPermission = hasAudioPermission,
                onRequestAudioPermission = {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                },
                onSaveMemo = { relativePath, sizeBytes, durationMillis ->
                    showQuickVoiceSheet = false
                    val noteId = currentEditingNoteId
                    if (noteId > 0L) {
                        viewModel.addVoiceMemoAttachment(noteId, relativePath, sizeBytes, durationMillis)
                    } else {
                        val targetDraft = latestEditorNote ?: activeEditingNote
                        if (targetDraft != null && !targetDraft.isLocked && !targetDraft.hasEncryptedPayload) {
                            viewModel.registerAttachmentUsage(relativePath)
                            pendingQuickVoiceAttachment = PendingQuickVoiceAttachment(
                                sessionKey = targetDraft.uid,
                                relativePath = relativePath,
                                sizeBytes = sizeBytes,
                                durationMillis = durationMillis,
                            )
                            viewModel.saveNote(targetDraft, latestEditorPlaintext, createRevision = false)
                        }
                    }
                },
                onDismiss = { showQuickVoiceSheet = false },
            )
        }
    }

    if (showTemplatesSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTemplatesSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            NoteTemplatesSheetContent(
                onSelectTemplate = { title, body, tags ->
                    showTemplatesSheet = false
                    openNewNoteEditor(title, body, tags)
                },
                onDismiss = { showTemplatesSheet = false },
            )
        }
    }

    if (showVaultBackupDialog) {
        NotesVaultBackupActionDialog(
            onExport = {
                haptics.tick()
                showVaultBackupDialog = false
                exportVaultLauncher.launch(DEFAULT_VAULT_FILENAME)
            },
            onImport = {
                haptics.tick()
                showVaultBackupDialog = false
                importVaultLauncher.launch(VAULT_IMPORT_MIME_TYPES)
            },
            onDismiss = { showVaultBackupDialog = false },
        )
    }

    val activePassphraseMode = passphraseDialogMode
    if (activePassphraseMode != null) {
        NotesVaultPassphraseDialog(
            mode = activePassphraseMode,
            onDismiss = {
                passphraseDialogModeName = null
                pendingVaultUriString = null
                syncAfterPassphrase = false
            },
            onConfirm = { chars ->
                val targetUri = pendingVaultUri
                val shouldSyncNow = syncAfterPassphrase
                passphraseDialogModeName = null
                pendingVaultUriString = null
                syncAfterPassphrase = false
                when (activePassphraseMode) {
                    NotesPassphraseDialogMode.EXPORT_VAULT -> {
                        if (targetUri != null) {
                            val minLen = NotesSyncController.MIN_PASSPHRASE_LENGTH
                            if (chars.size < minLen) {
                                LockedNoteCrypto.wipeChars(chars)
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        navLocalized(
                                            ru = "Парольная фраза должна содержать не менее $minLen символов",
                                            en = "Passphrase must be at least $minLen characters",
                                        )
                                    )
                                }
                            } else {
                                val notebooksCount = uiState.notebooks.size
                                val lockedCount = uiState.allNonTrashedNotes.count {
                                    it.isLocked || it.hasEncryptedPayload
                                } + uiState.trashedNotes.count {
                                    it.isLocked || it.hasEncryptedPayload
                                }
                                val passphraseCopy = chars.copyOf()
                                LockedNoteCrypto.wipeChars(chars)
                                scope.launch {
                                    try {
                                        val result = runCatchingCancellable {
                                            viewModel.syncController.exportToSaf(targetUri, passphraseCopy)
                                        }.getOrElse { error -> Result.failure(error) }
                                        result.onSuccess { totalCount ->
                                            val exportedNotes = (totalCount - notebooksCount).coerceAtLeast(0)
                                            snackbarHostState.showSnackbar(
                                                formatVaultExportSummary(
                                                    exportedNotesCount = exportedNotes,
                                                    lockedNotesCount = lockedCount,
                                                    notebooksCount = notebooksCount,
                                                )
                                            )
                                        }.onFailure {
                                            snackbarHostState.showSnackbar(
                                                navLocalized(
                                                    ru = "Не удалось сохранить резервную копию",
                                                    en = "Failed to save encrypted backup",
                                                )
                                            )
                                        }
                                    } finally {
                                        LockedNoteCrypto.wipeChars(passphraseCopy)
                                    }
                                }.invokeOnCompletion {
                                    LockedNoteCrypto.wipeChars(passphraseCopy)
                                }
                            }
                        } else {
                            LockedNoteCrypto.wipeChars(chars)
                        }
                    }
                    NotesPassphraseDialogMode.IMPORT_VAULT -> {
                        if (targetUri != null) {
                            viewModel.importVaultFromUri(targetUri, chars)
                        } else {
                            LockedNoteCrypto.wipeChars(chars)
                        }
                    }
                    NotesPassphraseDialogMode.SYNC -> {
                        syncPassphrase?.let(LockedNoteCrypto::wipeChars)
                        syncPassphrase = chars.copyOf()
                        LockedNoteCrypto.wipeChars(chars)
                        viewModel.refreshSyncState(passphraseConfigured = true)
                        if (shouldSyncNow) {
                            val activePass = syncPassphrase
                            if (activePass != null && activePass.isNotEmpty()) {
                                viewModel.syncNowWithSaf(activePass.copyOf())
                            }
                        }
                    }
                }
            },
        )
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            PharosAboutSupportContent(
                appName = appName,
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                    }
                },
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    scope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                },
            )
        }
    }

    if (showMarkdownCheatSheet) {
        MarkdownCheatSheetBottomSheet(
            onDismiss = { showMarkdownCheatSheet = false },
            onCopyFeedback = { showNotice(copiedMessage) },
        )
    }

    previewAttachment?.let { attachment ->
        AttachmentViewerDialog(
            attachment = attachment,
            onDismiss = { previewAttachment = null },
            onDelete = {
                previewAttachment = null
                viewModel.deleteAttachment(attachment)
            },
        )
    }

    val activeUpdateRelease = pendingUpdateRelease
    if (activeUpdateRelease != null) {
        PharosUpdateChangelogDialog(
            currentVersion = BuildConfig.VERSION_NAME,
            releaseTitle = activeUpdateRelease.title.ifBlank { activeUpdateRelease.tagName },
            releaseVersion = activeUpdateRelease.versionName.ifBlank { activeUpdateRelease.tagName },
            publishedAt = activeUpdateRelease.publishedAtIso,
            changelogText = activeUpdateRelease.sanitizedChangelog,
            onOpenRelease = {
                val safeUrl = validateGitHubReleaseUrl(activeUpdateRelease.htmlUrl)
                pendingUpdateRelease = null
                if (safeUrl == null) {
                    showNotice(updateInvalidUrlMsg)
                } else {
                    openLinkWithFallback(safeUrl)
                }
            },
            onSkipVersion = {
                updatePreferences.setDismissedTag(activeUpdateRelease.tagName)
                pendingUpdateRelease = null
            },
            onDismiss = {
                pendingUpdateRelease = null
            },
        )
    }
}

private fun validateGitHubReleaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val uri = Uri.parse(trimmed)
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    val path = uri.path ?: return null
    val encodedPath = uri.encodedPath?.lowercase(Locale.ROOT) ?: return null
    if (scheme != "https") return null
    if (host != ALLOWED_RELEASE_HOST) return null
    if (uri.userInfo != null) return null
    if (uri.port != -1 && uri.port != 443) return null
    if (!path.startsWith(ALLOWED_RELEASE_PATH_PREFIX, ignoreCase = true)) return null
    if (encodedPath.contains("..") ||
        encodedPath.contains("%2e") ||
        encodedPath.contains("%2f") ||
        encodedPath.contains("%5c")
    ) {
        return null
    }
    return trimmed
}

@Composable
private fun NotebooksTabContent(
    notebooks: List<Notebook>,
    noteCounts: Map<Long, Int>,
    onSelectNotebook: (Notebook) -> Unit,
    onCreateNotebook: () -> Unit,
    onEditNotebook: (Notebook) -> Unit,
    onRequestDeleteNotebook: (Notebook) -> Unit,
) {
    if (notebooks.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(PharosSpacing.md),
            contentAlignment = Alignment.Center,
        ) {
            PharosEmptyState(
                icon = Icons.Outlined.Folder,
                title = stringResource(R.string.notes_notebooks_empty_title),
                description = stringResource(R.string.notes_notebooks_empty_desc),
                actionLabel = stringResource(R.string.notes_notebooks_new),
                onAction = onCreateNotebook,
            )
        }
        return
    }

    val canDeleteAny = notebooks.size > 1
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            top = PharosSpacing.md,
            bottom = PharosSpacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md),
    ) {
        item(key = "notebooks_header_action") {
            OutlinedButton(
                onClick = onCreateNotebook,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(ExternalIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(text = stringResource(R.string.notes_notebooks_new))
            }
        }

        item(key = "notebooks_group") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.surface),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    notebooks.forEachIndexed { index, notebook ->
                        val count = noteCounts[notebook.id] ?: 0
                        val canDelete = canDeleteAny && !notebook.isDefault
                        NotebookRow(
                            notebook = notebook,
                            noteCount = count,
                            canDelete = canDelete,
                            onClick = { onSelectNotebook(notebook) },
                            onEdit = { onEditNotebook(notebook) },
                            onDelete = { onRequestDeleteNotebook(notebook) },
                        )
                        if (index < notebooks.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookRow(
    notebook: Notebook,
    noteCount: Int,
    canDelete: Boolean,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val countLabel = pluralStringResource(R.plurals.notes_count, noteCount, noteCount)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(NotebookColorDotSize)
                .clip(CircleShape)
                .background(Color(notebook.colorArgb))
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                Text(
                    text = notebook.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (notebook.isDefault) {
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.chip),
                        color = PharosTheme.colors.accentSoft,
                        modifier = Modifier.widthIn(max = DefaultBadgeMaxWidth),
                    ) {
                        Text(
                            text = stringResource(R.string.notes_notebooks_default_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Text(
                text = countLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.notes_notebooks_edit_action),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(ActionIconSize),
            )
        }
        if (canDelete) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.notes_notebooks_delete_action),
                    tint = PharosTheme.colors.danger,
                    modifier = Modifier.size(ActionIconSize),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotebookEditorDialog(
    existing: Notebook?,
    onSave: (name: String, colorArgb: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var selectedColor by rememberSaveable(existing?.id) {
        mutableIntStateOf(existing?.colorArgb ?: DEFAULT_NOTEBOOK_COLOR_ARGB)
    }
    val canSave = name.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (existing == null) R.string.notes_notebooks_new_title
                    else R.string.notes_notebooks_edit_title
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(text = stringResource(R.string.notes_notebooks_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { if (canSave) onSave(name.trim(), selectedColor) }
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    Text(
                        text = stringResource(R.string.notes_notebooks_color_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                    ) {
                        NotebookColorOptions.forEach { option ->
                            val isSelected = option.colorArgb == selectedColor
                            val optionLabel = stringResource(option.labelRes)
                            Box(
                                modifier = Modifier
                                    .size(ColorSwatchSize)
                                    .clip(CircleShape)
                                    .background(Color(option.colorArgb))
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(
                                                width = SelectedRingWidth,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                shape = CircleShape,
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .semantics {
                                        contentDescription = optionLabel
                                        selected = isSelected
                                    }
                                    .clickable { selectedColor = option.colorArgb },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(ExternalIconSize),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), selectedColor) },
                enabled = canSave,
            ) {
                Text(text = stringResource(R.string.notes_notebooks_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_notebooks_cancel))
            }
        },
    )
}

@Composable
private fun UnlockNoteDialog(
    noteTitle: String,
    isLoading: Boolean,
    errorRes: Int?,
    onClearError: () -> Unit,
    onSubmit: (CharArray) -> Unit,
    onDismiss: () -> Unit,
) {
    var passphrase by remember { mutableStateOf("") }
    var showSecret by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            passphrase = ""
        }
    }

    val submitNow: () -> Unit = {
        val chars = passphrase.toCharArray()
        passphrase = ""
        onSubmit(chars)
    }

    AlertDialog(
        onDismissRequest = {
            passphrase = ""
            onDismiss()
        },
        icon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
            )
        },
        title = { Text(text = stringResource(R.string.notes_unlock_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = stringResource(R.string.notes_unlock_dialog_desc, noteTitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        if (errorRes != null) onClearError()
                    },
                    label = { Text(text = stringResource(R.string.notes_editor_passphrase_label)) },
                    singleLine = true,
                    enabled = !isLoading,
                    isError = errorRes != null,
                    supportingText = errorRes?.let { resId ->
                        { Text(text = stringResource(resId)) }
                    },
                    visualTransformation = if (showSecret) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (passphrase.isNotEmpty() && !isLoading) {
                                submitNow()
                            }
                        }
                    ),
                    trailingIcon = {
                        val toggleDesc = stringResource(
                            if (showSecret) R.string.notes_editor_passphrase_hide
                            else R.string.notes_editor_passphrase_show
                        )
                        IconButton(onClick = { showSecret = !showSecret }) {
                            Icon(
                                imageVector = if (showSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = toggleDesc,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = submitNow,
                enabled = passphrase.isNotEmpty() && !isLoading,
            ) {
                Text(text = stringResource(R.string.notes_unlock_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphrase = ""
                    onDismiss()
                },
                enabled = !isLoading,
            ) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        },
    )
}

@Composable
private fun CleartextExportConfirmDialog(
    kind: CleartextExportKind,
    lockedNotesSkippedCount: Int,
    isLockedSingleNote: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bodyText = when {
        kind == CleartextExportKind.ZIP && lockedNotesSkippedCount > 0 -> navLocalized(
            ru = "ZIP-архив сохраняется на диск без пароля и шифрования — любой, у кого есть доступ к файлу, сможет прочитать заметки.\n\nЗащищённые заметки ($lockedNotesSkippedCount) не войдут в ZIP. Чтобы сохранить все заметки под паролем, используйте резервную копию .phvault.",
            en = "The ZIP archive is saved without a password or encryption — anyone with access to the file can read these notes.\n\nLocked notes ($lockedNotesSkippedCount) will be skipped in the ZIP. To include every note under a password, use a .phvault backup.",
        )
        kind == CleartextExportKind.ZIP -> navLocalized(
            ru = "ZIP-архив сохраняется на диск без пароля и шифрования — любой, у кого есть доступ к файлу, сможет прочитать заметки. Для защищённого хранения используйте резервную копию .phvault.",
            en = "The ZIP archive is saved without a password or encryption — anyone with access to the file can read these notes. For password-protected storage, use a .phvault backup.",
        )
        isLockedSingleNote -> navLocalized(
            ru = "Файл ${kind.label} сохраняется на диск без пароля и шифрования — любой, у кого есть доступ к файлу, сможет его прочитать.\n\nЭта заметка защищена паролем, но в экспортированном файле она будет открытой.",
            en = "The ${kind.label} file is saved without a password or encryption — anyone with access to the file can read it.\n\nThis note is locked, but the exported file will be readable without a password.",
        )
        else -> navLocalized(
            ru = "Файл ${kind.label} сохраняется на диск без пароля и шифрования — любой, у кого есть доступ к файлу, сможет его прочитать.",
            en = "The ${kind.label} file is saved without a password or encryption — anyone with access to the file can read it.",
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = navLocalized(
                    ru = "Экспортировать без шифрования?",
                    en = "Export without encryption?",
                ),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(text = navLocalized(ru = "Экспортировать", en = "Export"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        },
    )
}

@Composable
private fun NotesVaultBackupActionDialog(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.notes_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                Text(
                    text = stringResource(R.string.notes_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.notes_vault_action_export),
                        subtitle = stringResource(R.string.notes_vault_action_export_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize),
                            )
                        },
                        onClick = onExport,
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.notes_vault_action_import),
                        subtitle = stringResource(R.string.notes_vault_action_import_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(DialogChevronSize),
                            )
                        },
                        onClick = onImport,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.notes_action_close))
            }
        },
    )
}

@Composable
private fun NotesVaultPassphraseDialog(
    mode: NotesPassphraseDialogMode,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    val minLength = NotesSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    DisposableEffect(mode) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    val requiresConfirm = mode == NotesPassphraseDialogMode.EXPORT_VAULT
    val requiresMinLength = mode != NotesPassphraseDialogMode.IMPORT_VAULT
    val isTooShort = requiresMinLength && passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> passphrase.length >= minLength && passphrase == confirmPassphrase
        NotesPassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        NotesPassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }

    val titleRes = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> R.string.notes_passphrase_export_title
        NotesPassphraseDialogMode.IMPORT_VAULT -> R.string.notes_passphrase_import_title
        NotesPassphraseDialogMode.SYNC -> R.string.notes_passphrase_sync_title
    }
    val bodyText = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> stringResource(R.string.notes_passphrase_export_body, minLength)
        NotesPassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.notes_passphrase_import_body)
        NotesPassphraseDialogMode.SYNC -> navLocalized(
            ru = "Хранится только в памяти для шифрования резервной копии синхронизации (минимум $minLength символов).",
            en = "Kept in memory only to encrypt your sync copy (at least $minLength characters).",
        )
    }
    val confirmRes = when (mode) {
        NotesPassphraseDialogMode.EXPORT_VAULT -> R.string.notes_passphrase_export_confirm
        NotesPassphraseDialogMode.IMPORT_VAULT -> R.string.notes_passphrase_import_confirm
        NotesPassphraseDialogMode.SYNC -> R.string.notes_passphrase_continue
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.notes_passphrase_label)) },
                    singleLine = true,
                    isError = isTooShort,
                    supportingText = if (isTooShort) {
                        { Text(stringResource(R.string.notes_passphrase_min_length, minLength)) }
                    } else {
                        null
                    },
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = if (visible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = stringResource(
                                    if (visible) R.string.notes_passphrase_hide_cd else R.string.notes_passphrase_show_cd
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (requiresConfirm) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text(stringResource(R.string.notes_passphrase_confirm_label)) },
                        singleLine = true,
                        isError = isMismatch,
                        supportingText = if (isMismatch) {
                            { Text(stringResource(R.string.notes_passphrase_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = if (visible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                        ),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    confirmPassphrase = ""
                    onConfirm(chars)
                },
            ) {
                Text(stringResource(confirmRes))
            }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss) {
                Text(stringResource(R.string.notes_list_cancel))
            }
        },
    )
}

@Composable
private fun NotesQuickCreateSpeedDial(
    expanded: Boolean,
    isRu: Boolean,
    onToggleExpanded: () -> Unit,
    onCreateNote: () -> Unit,
    onCreateChecklist: () -> Unit,
    onCreateVoiceNote: () -> Unit,
) {
    val fabRotation by animateFloatAsState(
        targetValue = if (expanded) FAB_EXPANDED_ROTATION_DEG else 0f,
        animationSpec = PharosMotion.pillSpring,
        label = "notesSpeedDialFabRotation",
    )
    val fabContentDesc = if (expanded) {
        if (isRu) "Закрыть меню создания" else "Close create menu"
    } else {
        stringResource(R.string.notes_list_create_note)
    }

    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(
                animationSpec = tween(
                    durationMillis = PharosMotion.OVERLAY_ENTER_MS,
                    easing = PharosMotion.standardEasing,
                )
            ) + expandVertically(
                animationSpec = tween(
                    durationMillis = PharosMotion.OVERLAY_ENTER_MS,
                    easing = PharosMotion.standardEasing,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(
                animationSpec = tween(
                    durationMillis = PharosMotion.OVERLAY_EXIT_MS,
                    easing = PharosMotion.exitEasing,
                )
            ) + shrinkVertically(
                animationSpec = tween(
                    durationMillis = PharosMotion.OVERLAY_EXIT_MS,
                    easing = PharosMotion.exitEasing,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                QuickCreateSpeedDialOption(
                    label = if (isRu) "Голосовая" else "Voice note",
                    icon = Icons.Rounded.Mic,
                    onClick = onCreateVoiceNote,
                )
                QuickCreateSpeedDialOption(
                    label = if (isRu) "Список дел" else "Checklist",
                    icon = Icons.Rounded.CheckBox,
                    onClick = onCreateChecklist,
                )
                QuickCreateSpeedDialOption(
                    label = if (isRu) "Заметка" else "Note",
                    icon = Icons.Outlined.Edit,
                    onClick = onCreateNote,
                )
            }
        }

        FloatingActionButton(
            onClick = onToggleExpanded,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = fabContentDesc,
                modifier = Modifier.graphicsLayer { rotationZ = fabRotation },
            )
        }
    }
}

@Composable
private fun QuickCreateSpeedDialOption(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val optionShape = RoundedCornerShape(PharosCornerRadius.surface)
    Surface(
        shape = optionShape,
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 1.dp,
        shadowElevation = SpeedDialShadowElevation,
        modifier = Modifier
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(optionShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(
                start = PharosSpacing.md,
                end = SpeedDialIconEndPadding,
                top = SpeedDialOptionVerticalPadding,
                bottom = SpeedDialOptionVerticalPadding,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(SpeedDialIconBadgeSize)
                    .clip(CircleShape)
                    .background(PharosTheme.colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize),
                )
            }
        }
    }
}
