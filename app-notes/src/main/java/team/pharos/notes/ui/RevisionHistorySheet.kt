package team.pharos.notes.ui

import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.WikilinkParser

private val PreviewCardShape = RoundedCornerShape(PharosCornerRadius.chip)
private val DeltaBadgeShape = RoundedCornerShape(PharosCornerRadius.pill)
private val HairlineWidth = 0.5.dp
private val ActionIconSize = 18.dp
private val ProtectedIconSize = 16.dp
private const val COLLAPSED_PREVIEW_MAX_LINES = 4
private const val DELTA_BADGE_ALPHA = 0.12f
private const val CONTENT_TYPE_REVISION_ROW = "revision_row"
private const val PROTECTED_HEADER_PHAR02 = "PHAR02"
private const val PROTECTED_HEADER_LEGACY = "ATEL01"
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SAME_YEAR_DATE_TIME_24H = "d MMM, HH:mm"
private const val SAME_YEAR_DATE_TIME_12H = "d MMM, h:mm a"
private const val FULL_DATE_TIME_24H = "d MMM yyyy, HH:mm"
private const val FULL_DATE_TIME_12H = "d MMM yyyy, h:mm a"

internal const val REVISION_PREVIEW_MAX_CHARS = 600
internal const val MAX_EXPANDED_PREVIEW_CHARS = 50_000

private val EXCESS_BLANK_LINES_REGEX = Regex("""\n{3,}""")
private val COLLAPSED_WHITESPACE_REGEX = Regex("""\s+""")

internal data class RevisionDiffSummary(
    val revisionWordCount: Int,
    val currentWordCount: Int,
    val wordDelta: Int,
    val revisionLineCount: Int,
    val isEmpty: Boolean,
    val isProtectedPayload: Boolean,
)

private data class RevisionDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val fullDateFormatter: DateTimeFormatter,
)

@Composable
fun RevisionHistorySheetContent(
    revisions: List<NoteRevision>,
    currentWordCount: Int,
    onRestoreRevision: (NoteRevision) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLocked: Boolean = false,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault() }
    val isRussian = locale.language.equals("ru", ignoreCase = true)
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(locale, use24Hour) { createRevisionDateFormatters(locale, use24Hour) }
    val haptics = rememberPharosHaptics()

    val sortedRevisions = remember(revisions) { sortRevisionsNewestFirst(revisions) }
    val revisionKeys = remember(sortedRevisions) { buildRevisionRowKeys(sortedRevisions) }
    var expandedKeys by remember { mutableStateOf(emptySet<String>()) }
    var pendingRestore by remember { mutableStateOf<NoteRevision?>(null) }

    LaunchedEffect(isLocked) {
        if (isLocked) {
            pendingRestore = null
            expandedKeys = emptySet()
        }
    }

    val todayTemplate = stringResource(R.string.notes_revisions_time_today)
    val yesterdayTemplate = if (isRussian) "Вчера, %1\$s" else "Yesterday, %1\$s"
    val unknownTimeLabel = if (isRussian) "Время не указано" else "Unknown time"

    Column(modifier = modifier.fillMaxWidth().navigationBarsPadding()) {
        RevisionSheetHeader(revisionCount = if (isLocked) 0 else sortedRevisions.size, onDismiss = onDismiss)
        PharosInsetDivider(startIndent = PharosSpacing.md)

        when {
            isLocked -> PharosEmptyState(
                icon = Icons.Rounded.Lock,
                title = if (isRussian) "История недоступна" else "History unavailable",
                description = if (isRussian) {
                    "Для заметок с паролем история изменений не сохраняется, чтобы защитить содержимое."
                } else {
                    "Revision history is disabled for password-protected notes to keep encrypted content private."
                },
                modifier = Modifier.fillMaxWidth(),
            )
            sortedRevisions.isEmpty() -> PharosEmptyState(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.notes_revisions_empty_title),
                description = stringResource(R.string.notes_revisions_empty_desc),
                modifier = Modifier.fillMaxWidth(),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = PharosSpacing.md),
            ) {
                itemsIndexed(
                    items = sortedRevisions,
                    key = { index, _ -> revisionKeys[index] },
                    contentType = { _, _ -> CONTENT_TYPE_REVISION_ROW },
                ) { index, revision ->
                    val stableKey = revisionKeys[index]
                    val isExpanded = stableKey in expandedKeys
                    val formattedTime = formatRevisionTimestampWithFormatters(
                        millis = revision.createdAtMillis,
                        formatters = dateFormatters,
                        locale = locale,
                        todayTemplate = todayTemplate,
                        yesterdayTemplate = yesterdayTemplate,
                        unknownLabel = unknownTimeLabel,
                    )
                    val diffSummary = remember(revision.id, revision.createdAtMillis, revision.title, revision.contentMarkdown, currentWordCount) {
                        computeRevisionDiffSummary(revision, currentWordCount)
                    }
                    val canRestore = canRestoreRevision(revision, isNoteLocked = isLocked)

                    RevisionHistoryRow(
                        revision = revision,
                        formattedTime = formattedTime,
                        diffSummary = diffSummary,
                        isRussian = isRussian,
                        isExpanded = isExpanded,
                        canRestore = canRestore,
                        onToggleExpanded = {
                            haptics.tick()
                            expandedKeys = if (isExpanded) expandedKeys - stableKey else expandedKeys + stableKey
                        },
                        onRequestRestore = {
                            if (canRestore) {
                                haptics.tick()
                                pendingRestore = revision
                            }
                        },
                    )
                    if (index < sortedRevisions.lastIndex) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                }
            }
        }
    }

    if (!isLocked) {
        pendingRestore?.let { target ->
            val targetSummary = remember(target.id, target.createdAtMillis, target.title, target.contentMarkdown, currentWordCount) {
                computeRevisionDiffSummary(target, currentWordCount)
            }
            val targetTimestamp = formatRevisionTimestampWithFormatters(
                millis = target.createdAtMillis,
                formatters = dateFormatters,
                locale = locale,
                todayTemplate = todayTemplate,
                yesterdayTemplate = yesterdayTemplate,
                unknownLabel = unknownTimeLabel,
            )
            val targetTitle = sanitizeSingleLineLabel(target.title)
                .ifEmpty { stringResource(R.string.notes_revisions_untitled) }
            var restoreSubmitted by remember(target.id, target.createdAtMillis) { mutableStateOf(false) }

            RestoreRevisionConfirmDialog(
                revisionTitle = targetTitle,
                formattedTimestamp = targetTimestamp,
                diffSummary = targetSummary,
                isRussian = isRussian,
                onConfirm = {
                    if (!restoreSubmitted && canRestoreRevision(target, isNoteLocked = isLocked)) {
                        restoreSubmitted = true
                        haptics.confirm()
                        pendingRestore = null
                        onRestoreRevision(target)
                    }
                },
                onDismiss = { pendingRestore = null },
            )
        }
    }
}

@Composable
private fun RevisionSheetHeader(revisionCount: Int, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xxs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.notes_revisions_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (revisionCount > 0) {
                Text(
                    text = stringResource(R.string.notes_revisions_count_label, revisionCount),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_revisions_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RevisionHistoryRow(
    revision: NoteRevision,
    formattedTime: String,
    diffSummary: RevisionDiffSummary,
    isRussian: Boolean,
    isExpanded: Boolean,
    canRestore: Boolean,
    onToggleExpanded: () -> Unit,
    onRequestRestore: () -> Unit,
) {
    val previewResult = remember(revision.id, revision.createdAtMillis, revision.contentMarkdown) {
        buildRevisionPreviewSnippet(revision.contentMarkdown)
    }
    val expandedText = remember(revision.id, revision.createdAtMillis, revision.contentMarkdown, isExpanded) {
        if (isExpanded) sanitizeExpandedRevisionText(revision.contentMarkdown) else ""
    }
    var hasLayoutOverflow by remember(revision.id, revision.createdAtMillis, revision.contentMarkdown) { mutableStateOf(false) }

    val isProtected = diffSummary.isProtectedPayload
    val hasContent = !isProtected && previewResult.first.isNotEmpty()
    val canExpand = hasContent && (hasLayoutOverflow || previewResult.second || isExpanded)
    val wordsText = stringResource(R.string.notes_revisions_words_count, diffSummary.revisionWordCount)
    val metaSubtitle = remember(wordsText, diffSummary, isRussian) {
        formatRevisionRowMeta(wordsLabel = wordsText, summary = diffSummary, isRussian = isRussian)
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formattedTime,
                    style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = metaSubtitle,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!isProtected) {
                WordDeltaBadge(delta = diffSummary.wordDelta)
            }
        }

        val displayTitle = if (isProtected) "" else sanitizeSingleLineLabel(revision.title)
        val titleText = when {
            isProtected -> if (isRussian) "Защищённая версия" else "Protected revision"
            displayTitle.isNotEmpty() -> displayTitle
            else -> stringResource(R.string.notes_revisions_untitled)
        }
        Text(
            text = titleText,
            style = MaterialTheme.typography.titleSmall,
            color = if (displayTitle.isNotEmpty() && !isProtected) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        RevisionPreviewCard(
            collapsedSnippet = previewResult.first,
            expandedText = expandedText,
            isProtected = isProtected,
            isRussian = isRussian,
            isExpanded = isExpanded,
            isExpandable = canExpand,
            onToggleExpanded = if (hasContent) onToggleExpanded else null,
            onCollapsedOverflow = { overflows -> hasLayoutOverflow = overflows },
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (canExpand) {
                RevisionExpandToggle(isExpanded = isExpanded, onClick = onToggleExpanded, modifier = Modifier.weight(1f, fill = false))
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            val restoreTint = if (canRestore) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
            TextButton(
                onClick = onRequestRestore,
                enabled = canRestore,
                modifier = Modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget),
                contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = restoreTint,
                    modifier = Modifier.size(ActionIconSize),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.notes_revisions_restore),
                    style = MaterialTheme.typography.labelLarge,
                    color = restoreTint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun WordDeltaBadge(delta: Int) {
    val label = formatSignedDelta(delta)
    val contentDesc = stringResource(R.string.notes_revisions_delta_cd, label)
    val (backgroundColor, textColor) = when {
        delta > 0 -> PharosTheme.colors.success.copy(alpha = DELTA_BADGE_ALPHA) to PharosTheme.colors.success
        delta < 0 -> PharosTheme.colors.danger.copy(alpha = DELTA_BADGE_ALPHA) to PharosTheme.colors.danger
        else -> PharosTheme.colors.surfaceSubtle to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = Modifier
            .clip(DeltaBadgeShape)
            .background(backgroundColor)
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RevisionPreviewCard(
    collapsedSnippet: String,
    expandedText: String,
    isProtected: Boolean,
    isRussian: Boolean,
    isExpanded: Boolean,
    isExpandable: Boolean,
    onToggleExpanded: (() -> Unit)?,
    onCollapsedOverflow: (Boolean) -> Unit,
) {
    val clickModifier = if (onToggleExpanded != null && !isExpanded && isExpandable && !isProtected) {
        Modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.notes_revisions_expand),
                onClick = onToggleExpanded,
            )
    } else {
        Modifier
    }

    Surface(
        modifier = Modifier.fillMaxWidth().clip(PreviewCardShape).then(clickModifier).animateContentSize(),
        shape = PreviewCardShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.sm, vertical = 10.dp)) {
            when {
                isProtected -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ProtectedIconSize),
                    )
                    Text(
                        text = if (isRussian) {
                            "Содержимое скрыто — защищённая запись недоступна для восстановления."
                        } else {
                            "Content hidden — protected entry cannot be restored."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                collapsedSnippet.isEmpty() -> Text(
                    text = stringResource(R.string.notes_revisions_empty_body),
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                isExpanded -> SelectionContainer {
                    Text(
                        text = expandedText.ifEmpty { collapsedSnippet },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                else -> Text(
                    text = collapsedSnippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = COLLAPSED_PREVIEW_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { layoutResult -> onCollapsedOverflow(layoutResult.hasVisualOverflow) },
                )
            }
        }
    }
}

@Composable
private fun RevisionExpandToggle(isExpanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rotation by animateFloatAsState(targetValue = if (isExpanded) 180f else 0f, label = "revision_expand_chevron")
    TextButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget),
        contentPadding = PaddingValues(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
    ) {
        Text(
            text = stringResource(if (isExpanded) R.string.notes_revisions_collapse else R.string.notes_revisions_expand),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(ActionIconSize).rotate(rotation),
        )
    }
}

@Composable
private fun RestoreRevisionConfirmDialog(
    revisionTitle: String,
    formattedTimestamp: String,
    diffSummary: RevisionDiffSummary,
    isRussian: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clearsBodyText = diffSummary.revisionWordCount == 0 && diffSummary.currentWordCount > 0
    val diffDescription = remember(diffSummary, isRussian) { formatRevisionDiffSummary(diffSummary, isRussian) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = if (clearsBodyText) {
            { Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = PharosTheme.colors.warning) }
        } else {
            null
        },
        title = {
            Text(
                text = stringResource(R.string.notes_revisions_restore_title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = PreviewCardShape,
                    color = PharosTheme.colors.surfaceSubtle,
                    border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                    tonalElevation = 0.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = revisionTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = diffDescription,
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.notes_revisions_restore_message, formattedTimestamp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (clearsBodyText) {
                    Text(
                        text = if (isRussian) {
                            "В выбранной версии нет текста — текущее содержимое заметки будет очищено."
                        } else {
                            "This revision has an empty body — current note text will be cleared."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.warning,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_revisions_restore_confirm),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_revisions_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

internal fun sortRevisionsNewestFirst(revisions: List<NoteRevision>): List<NoteRevision> =
    revisions.sortedWith(compareByDescending<NoteRevision> { it.createdAtMillis }.thenByDescending { it.id })

internal fun buildRevisionRowKeys(revisions: List<NoteRevision>): List<String> {
    val seen = HashSet<String>(revisions.size)
    return revisions.mapIndexed { index, revision ->
        val base = if (revision.id > 0L) {
            "rev_${revision.id}"
        } else {
            "rev_unsaved_${revision.createdAtMillis}_${revision.noteId}_$index"
        }
        if (seen.add(base)) base else "${base}_$index"
    }
}

internal fun isProtectedRevisionPayload(content: String): Boolean {
    if (content.isEmpty()) return false
    if (content.indexOf('\u0000') >= 0) return true
    val trimmed = content.trimStart()
    return trimmed.startsWith(PROTECTED_HEADER_PHAR02) || trimmed.startsWith(PROTECTED_HEADER_LEGACY)
}

internal fun canRestoreRevision(revision: NoteRevision, isNoteLocked: Boolean = false): Boolean {
    if (isNoteLocked) return false
    if (isProtectedRevisionPayload(revision.contentMarkdown)) return false
    return revision.title.isNotBlank() || revision.contentMarkdown.isNotBlank()
}

internal fun computeRevisionDiffSummary(revision: NoteRevision, currentWordCount: Int): RevisionDiffSummary {
    val safeCurrentWords = currentWordCount.coerceAtLeast(0)
    if (isProtectedRevisionPayload(revision.contentMarkdown)) {
        return RevisionDiffSummary(
            revisionWordCount = 0,
            currentWordCount = safeCurrentWords,
            wordDelta = 0,
            revisionLineCount = 0,
            isEmpty = false,
            isProtectedPayload = true,
        )
    }
    val isEmpty = revision.title.isBlank() && revision.contentMarkdown.isBlank()
    val words = WikilinkParser.countWords(revision.contentMarkdown)
    val nonBlankLines = if (revision.contentMarkdown.isBlank()) {
        0
    } else {
        revision.contentMarkdown.lineSequence().count { it.isNotBlank() }
    }
    return RevisionDiffSummary(
        revisionWordCount = words,
        currentWordCount = safeCurrentWords,
        wordDelta = words - safeCurrentWords,
        revisionLineCount = nonBlankLines,
        isEmpty = isEmpty,
        isProtectedPayload = false,
    )
}

internal fun formatSignedDelta(delta: Int): String = if (delta > 0) "+$delta" else delta.toString()

internal fun formatRevisionDiffSummary(summary: RevisionDiffSummary, isRussian: Boolean): String {
    if (summary.isProtectedPayload) {
        return if (isRussian) "Содержимое защищено паролем" else "Content is password-protected"
    }
    if (summary.isEmpty) {
        return if (isRussian) "Пустая версия" else "Empty revision"
    }
    val wordsPart = when {
        isRussian -> "${summary.revisionWordCount} сл."
        summary.revisionWordCount == 1 -> "1 word"
        else -> "${summary.revisionWordCount} words"
    }
    val deltaPart = when {
        summary.wordDelta > 0 -> if (isRussian) "+${summary.wordDelta} к текущей" else "+${summary.wordDelta} vs current"
        summary.wordDelta < 0 -> if (isRussian) "${summary.wordDelta} к текущей" else "${summary.wordDelta} vs current"
        else -> if (isRussian) "как в текущей" else "same as current"
    }
    return "$wordsPart · $deltaPart"
}

private fun formatRevisionRowMeta(wordsLabel: String, summary: RevisionDiffSummary, isRussian: Boolean): String {
    if (summary.isProtectedPayload) return if (isRussian) "Защищённое содержимое" else "Protected content"
    if (summary.revisionLineCount <= 0) return wordsLabel
    return "$wordsLabel · ${formatLineCount(summary.revisionLineCount, isRussian)}"
}

private fun formatLineCount(count: Int, isRussian: Boolean): String {
    if (!isRussian) return if (count == 1) "1 line" else "$count lines"
    val mod100 = count % 100
    val mod10 = count % 10
    val noun = when {
        mod100 in 11..14 -> "строк"
        mod10 == 1 -> "строка"
        mod10 in 2..4 -> "строки"
        else -> "строк"
    }
    return "$count $noun"
}

internal fun buildRevisionPreviewSnippet(
    contentMarkdown: String,
    maxChars: Int = REVISION_PREVIEW_MAX_CHARS,
): Pair<String, Boolean> {
    if (maxChars <= 0 || isProtectedRevisionPayload(contentMarkdown)) return "" to false
    val cleaned = sanitizeRevisionBodyText(contentMarkdown)
        .replace(EXCESS_BLANK_LINES_REGEX, "\n\n")
        .trim()
    if (cleaned.isEmpty()) return "" to false
    if (cleaned.length <= maxChars) return cleaned to false

    val limit = (maxChars - 1).coerceAtLeast(1)
    val rawSlice = cleaned.substring(0, limit)
    val breakIndex = rawSlice.indexOfLast { it.isWhitespace() }
    val trimmedSlice = if (breakIndex >= limit / 2) rawSlice.substring(0, breakIndex).trimEnd() else rawSlice.trimEnd()
    val snippet = if (trimmedSlice.isNotEmpty()) "$trimmedSlice…" else "${rawSlice.trimEnd()}…"
    return snippet to true
}

internal fun sanitizeExpandedRevisionText(
    contentMarkdown: String,
    maxChars: Int = MAX_EXPANDED_PREVIEW_CHARS,
): String {
    if (maxChars <= 0 || isProtectedRevisionPayload(contentMarkdown)) return ""
    val cleaned = sanitizeRevisionBodyText(contentMarkdown)
    if (cleaned.length <= maxChars) return cleaned
    val limit = (maxChars - 1).coerceAtLeast(1)
    return "${cleaned.substring(0, limit).trimEnd()}…"
}

private fun sanitizeRevisionBodyText(raw: String): String {
    if (raw.isEmpty()) return ""
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    val out = StringBuilder(normalized.length)
    for (ch in normalized) {
        if (ch == '\n' || ch == '\t' || !ch.isISOControl()) out.append(ch)
    }
    return out.toString()
}

private fun sanitizeSingleLineLabel(raw: String): String {
    if (raw.isBlank()) return ""
    val out = StringBuilder(raw.length)
    for (ch in raw) {
        when {
            ch == '\n' || ch == '\r' || ch == '\t' -> out.append(' ')
            !ch.isISOControl() -> out.append(ch)
        }
    }
    return out.toString().replace(COLLAPSED_WHITESPACE_REGEX, " ").trim()
}

private fun createRevisionDateFormatters(
    locale: Locale,
    use24Hour: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
): RevisionDateFormatters = RevisionDateFormatters(
    zone = zone,
    today = today,
    timeFormatter = DateTimeFormatter.ofPattern(if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H, locale),
    sameYearFormatter = DateTimeFormatter.ofPattern(if (use24Hour) SAME_YEAR_DATE_TIME_24H else SAME_YEAR_DATE_TIME_12H, locale),
    fullDateFormatter = DateTimeFormatter.ofPattern(if (use24Hour) FULL_DATE_TIME_24H else FULL_DATE_TIME_12H, locale),
)

internal fun formatRevisionTimestamp(
    millis: Long,
    nowMillis: Long,
    zone: ZoneId,
    locale: Locale,
    use24Hour: Boolean,
    todayTemplate: String,
    yesterdayTemplate: String,
    unknownLabel: String,
): String {
    if (millis <= 0L) return unknownLabel
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val formatters = createRevisionDateFormatters(locale = locale, use24Hour = use24Hour, zone = zone, today = today)
    return formatRevisionTimestampWithFormatters(millis, formatters, locale, todayTemplate, yesterdayTemplate, unknownLabel)
}

private fun formatRevisionTimestampWithFormatters(
    millis: Long,
    formatters: RevisionDateFormatters,
    locale: Locale,
    todayTemplate: String,
    yesterdayTemplate: String,
    unknownLabel: String,
): String {
    if (millis <= 0L) return unknownLabel
    val dateTime = Instant.ofEpochMilli(millis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> String.format(locale, todayTemplate, formatters.timeFormatter.format(dateTime))
        date == formatters.today.minusDays(1) -> String.format(locale, yesterdayTemplate, formatters.timeFormatter.format(dateTime))
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(dateTime)
        else -> formatters.fullDateFormatter.format(dateTime)
    }
}
