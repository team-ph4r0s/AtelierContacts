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
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
private const val COLLAPSED_PREVIEW_MAX_LINES = 4
private const val DELTA_BADGE_ALPHA = 0.12f
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SAME_YEAR_DATE_TIME_24H = "d MMM, HH:mm"
private const val SAME_YEAR_DATE_TIME_12H = "d MMM, h:mm a"
private const val FULL_DATE_TIME_24H = "d MMM yyyy, HH:mm"
private const val FULL_DATE_TIME_12H = "d MMM yyyy, h:mm a"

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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        configuration.locales.get(0) ?: Locale.getDefault()
    }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(locale, use24Hour) {
        createRevisionDateFormatters(locale, use24Hour)
    }
    val haptics = rememberPharosHaptics()

    val sortedRevisions = remember(revisions) {
        revisions.sortedWith(
            compareByDescending<NoteRevision> { it.createdAtMillis }
                .thenByDescending { it.id }
        )
    }

    var expandedKeys by remember { mutableStateOf(emptySet<Long>()) }
    var pendingRestore by remember { mutableStateOf<NoteRevision?>(null) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        RevisionSheetHeader(
            revisionCount = sortedRevisions.size,
            onDismiss = onDismiss
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)

        if (sortedRevisions.isEmpty()) {
            PharosEmptyState(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.notes_revisions_empty_title),
                description = stringResource(R.string.notes_revisions_empty_desc),
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = PharosSpacing.md)
            ) {
                itemsIndexed(
                    items = sortedRevisions,
                    key = { index, revision -> revisionStableKey(revision, index) }
                ) { index, revision ->
                    val stableKey = revisionStableKey(revision, index)
                    val isExpanded = stableKey in expandedKeys
                    val formattedTime = formatRevisionTimestamp(
                        millis = revision.createdAtMillis,
                        formatters = dateFormatters,
                        locale = locale,
                        todayTemplate = stringResource(R.string.notes_revisions_time_today)
                    )
                    val wordCount = remember(revision.id, revision.contentMarkdown) {
                        WikilinkParser.countWords(revision.contentMarkdown)
                    }

                    RevisionHistoryRow(
                        revision = revision,
                        formattedTime = formattedTime,
                        wordCount = wordCount,
                        wordDelta = wordCount - currentWordCount,
                        isExpanded = isExpanded,
                        onToggleExpanded = {
                            haptics.tick()
                            expandedKeys = if (isExpanded) {
                                expandedKeys - stableKey
                            } else {
                                expandedKeys + stableKey
                            }
                        },
                        onRequestRestore = {
                            haptics.tick()
                            pendingRestore = revision
                        }
                    )

                    if (index < sortedRevisions.lastIndex) {
                        PharosInsetDivider(startIndent = PharosSpacing.md)
                    }
                }
            }
        }
    }

    pendingRestore?.let { target ->
        val targetTimestamp = formatRevisionTimestamp(
            millis = target.createdAtMillis,
            formatters = dateFormatters,
            locale = locale,
            todayTemplate = stringResource(R.string.notes_revisions_time_today)
        )
        RestoreRevisionConfirmDialog(
            formattedTimestamp = targetTimestamp,
            onConfirm = {
                haptics.confirm()
                pendingRestore = null
                onRestoreRevision(target)
            },
            onDismiss = { pendingRestore = null }
        )
    }
}

@Composable
private fun RevisionSheetHeader(
    revisionCount: Int,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = PharosSpacing.xxs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.notes_revisions_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (revisionCount > 0) {
                Text(
                    text = stringResource(R.string.notes_revisions_count_label, revisionCount),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_revisions_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RevisionHistoryRow(
    revision: NoteRevision,
    formattedTime: String,
    wordCount: Int,
    wordDelta: Int,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onRequestRestore: () -> Unit
) {
    var hasOverflow by remember(revision.id, revision.contentMarkdown) { mutableStateOf(false) }
    val hasContent = revision.contentMarkdown.isNotBlank()
    val showToggleCue = hasContent && (hasOverflow || isExpanded)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formattedTime,
                    style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.notes_revisions_words_count, wordCount),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            WordDeltaBadge(delta = wordDelta)
        }

        val displayTitle = revision.title.trim()
        Text(
            text = displayTitle.ifEmpty { stringResource(R.string.notes_revisions_untitled) },
            style = MaterialTheme.typography.titleSmall,
            color = if (displayTitle.isNotEmpty()) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        RevisionPreviewCard(
            contentMarkdown = revision.contentMarkdown,
            isExpanded = isExpanded,
            onToggleExpanded = if (hasContent) onToggleExpanded else null,
            onCollapsedOverflow = { overflows -> hasOverflow = overflows }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (showToggleCue) {
                RevisionExpandToggle(
                    isExpanded = isExpanded,
                    onClick = onToggleExpanded,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            TextButton(
                onClick = onRequestRestore,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ActionIconSize)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.notes_revisions_restore),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RevisionPreviewCard(
    contentMarkdown: String,
    isExpanded: Boolean,
    onToggleExpanded: (() -> Unit)?,
    onCollapsedOverflow: (Boolean) -> Unit
) {
    val isCardClickable = onToggleExpanded != null && !isExpanded
    val clickModifier = if (isCardClickable) {
        Modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.notes_revisions_expand),
                onClick = onToggleExpanded
            )
    } else {
        Modifier
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PreviewCardShape)
            .then(clickModifier)
            .animateContentSize(),
        shape = PreviewCardShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = 10.dp)
        ) {
            when {
                contentMarkdown.isBlank() -> {
                    Text(
                        text = stringResource(R.string.notes_revisions_empty_body),
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                isExpanded -> {
                    SelectionContainer {
                        Text(
                            text = contentMarkdown,
                            style = PharosTextStyles.monoCode,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                else -> {
                    Text(
                        text = contentMarkdown,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = COLLAPSED_PREVIEW_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            onCollapsedOverflow(layoutResult.hasVisualOverflow)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RevisionExpandToggle(
    isExpanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val rotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "revision_expand_chevron"
    )
    TextButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
        contentPadding = PaddingValues(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
    ) {
        Text(
            text = stringResource(
                if (isExpanded) R.string.notes_revisions_collapse else R.string.notes_revisions_expand
            ),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(ActionIconSize)
                .rotate(rotation)
        )
    }
}

@Composable
private fun RestoreRevisionConfirmDialog(
    formattedTimestamp: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.notes_revisions_restore_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Text(
                text = stringResource(R.string.notes_revisions_restore_message, formattedTimestamp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.notes_revisions_restore_confirm),
                    style = MaterialTheme.typography.labelLarge,
                    color = PharosTheme.colors.accentInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.notes_revisions_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

private fun createRevisionDateFormatters(
    locale: Locale,
    use24Hour: Boolean
): RevisionDateFormatters {
    val zone = ZoneId.systemDefault()
    return RevisionDateFormatters(
        zone = zone,
        today = LocalDate.now(zone),
        timeFormatter = DateTimeFormatter.ofPattern(
            if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H,
            locale
        ),
        sameYearFormatter = DateTimeFormatter.ofPattern(
            if (use24Hour) SAME_YEAR_DATE_TIME_24H else SAME_YEAR_DATE_TIME_12H,
            locale
        ),
        fullDateFormatter = DateTimeFormatter.ofPattern(
            if (use24Hour) FULL_DATE_TIME_24H else FULL_DATE_TIME_12H,
            locale
        )
    )
}

private fun formatRevisionTimestamp(
    millis: Long,
    formatters: RevisionDateFormatters,
    locale: Locale,
    todayTemplate: String
): String {
    if (millis <= 0L) return ""
    val dateTime = Instant.ofEpochMilli(millis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> String.format(
            locale,
            todayTemplate,
            formatters.timeFormatter.format(dateTime)
        )
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(dateTime)
        else -> formatters.fullDateFormatter.format(dateTime)
    }
}

private fun formatSignedDelta(delta: Int): String = when {
    delta > 0 -> "+$delta"
    else -> delta.toString()
}

private fun revisionStableKey(revision: NoteRevision, index: Int): Long =
    if (revision.id != 0L) revision.id else -(index.toLong() + 1L)
