package team.pharos.notes.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteItem

private val AutocompleteBarHeight = 48.dp
private val SuggestionPillHeight = 32.dp
private val SuggestionPillMaxWidth = 188.dp
private val SuggestionIconSize = 14.dp
private val HairlineWidth = 0.5.dp
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private const val PILL_BORDER_ALPHA = 0.18f
private const val MAX_SUGGESTIONS = 8

object EditorAutocompleteDetector {
    private val hexColorRegex = Regex("""^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$""")

    sealed interface AutocompleteTrigger {
        val query: String
        val replaceStart: Int

        data class Wikilink(
            override val query: String,
            override val replaceStart: Int
        ) : AutocompleteTrigger

        data class Tag(
            override val query: String,
            override val replaceStart: Int
        ) : AutocompleteTrigger
    }

    fun detectTrigger(text: String, cursor: Int): AutocompleteTrigger? {
        if (text.isEmpty() || cursor <= 0 || cursor > text.length) return null
        return detectWikilinkTrigger(text, cursor) ?: detectTagTrigger(text, cursor)
    }

    fun applySuggestion(
        text: String,
        cursor: Int,
        trigger: AutocompleteTrigger,
        value: String
    ): Pair<String, Int> {
        val safeCursor = cursor.coerceIn(0, text.length)
        val safeStart = trigger.replaceStart.coerceIn(0, safeCursor)
        val replacement = when (trigger) {
            is AutocompleteTrigger.Wikilink -> "[[${value.trim()}]]"
            is AutocompleteTrigger.Tag -> "#${value.trim().removePrefix("#")} "
        }
        val updated = buildString(safeStart + replacement.length + (text.length - safeCursor)) {
            append(text, 0, safeStart)
            append(replacement)
            append(text, safeCursor, text.length)
        }
        return updated to (safeStart + replacement.length)
    }

    private fun detectWikilinkTrigger(text: String, cursor: Int): AutocompleteTrigger.Wikilink? {
        if (cursor < 2) return null
        val openIndex = text.lastIndexOf("[[", startIndex = cursor - 2)
        if (openIndex < 0) return null
        val between = text.substring(openIndex + 2, cursor)
        if (between.contains("]]") ||
            between.contains(']') ||
            between.contains('|') ||
            between.contains('\n') ||
            between.contains('\r')
        ) {
            return null
        }
        return AutocompleteTrigger.Wikilink(query = between, replaceStart = openIndex)
    }

    private fun detectTagTrigger(text: String, cursor: Int): AutocompleteTrigger.Tag? {
        var idx = cursor - 1
        while (idx >= 0 && !text[idx].isWhitespace()) {
            idx--
        }
        val tokenStart = idx + 1
        if (tokenStart >= cursor || text[tokenStart] != '#') return null
        val query = text.substring(tokenStart + 1, cursor)
        if (query.contains('#')) return null
        if (query.isNotEmpty() && hexColorRegex.matches(query)) return null
        return AutocompleteTrigger.Tag(query = query, replaceStart = tokenStart)
    }
}

private data class AutocompleteDisplayState(
    val isWikilink: Boolean,
    val items: List<String>,
)

@Composable
fun EditorAutocompleteBar(
    trigger: EditorAutocompleteDetector.AutocompleteTrigger?,
    allNotes: List<NoteItem>,
    allTags: List<String>,
    currentNoteId: Long,
    onSelectSuggestion: (value: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val suggestions = remember(trigger, allNotes, allTags, currentNoteId) {
        when (trigger) {
            is EditorAutocompleteDetector.AutocompleteTrigger.Wikilink -> {
                filterWikilinkSuggestions(
                    notes = allNotes,
                    currentNoteId = currentNoteId,
                    query = trigger.query
                )
            }
            is EditorAutocompleteDetector.AutocompleteTrigger.Tag -> {
                filterTagSuggestions(
                    tags = allTags,
                    query = trigger.query
                )
            }
            null -> emptyList()
        }
    }

    val isVisible = trigger != null && suggestions.isNotEmpty()
    var lastDisplayState by remember {
        mutableStateOf<AutocompleteDisplayState?>(null)
    }
    LaunchedEffect(trigger, suggestions) {
        if (trigger != null && suggestions.isNotEmpty()) {
            lastDisplayState = AutocompleteDisplayState(
                isWikilink = trigger is EditorAutocompleteDetector.AutocompleteTrigger.Wikilink,
                items = suggestions
            )
        }
    }

    val displayState = if (trigger != null && suggestions.isNotEmpty()) {
        AutocompleteDisplayState(
            isWikilink = trigger is EditorAutocompleteDetector.AutocompleteTrigger.Wikilink,
            items = suggestions
        )
    } else {
        lastDisplayState
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(),
        modifier = modifier
    ) {
        val state = displayState ?: return@AnimatedVisibility
        val barPaneTitle = stringResource(
            if (state.isWikilink) {
                R.string.notes_autocomplete_bar_label_wikilink
            } else {
                R.string.notes_autocomplete_bar_label_tag
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .semantics { paneTitle = barPaneTitle }
        ) {
            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = AutocompleteBarHeight),
                contentPadding = PaddingValues(horizontal = PharosSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(
                    items = state.items,
                    key = { value -> "${if (state.isWikilink) "w" else "t"}:$value" }
                ) { suggestion ->
                    AutocompleteSuggestionPill(
                        value = suggestion,
                        isWikilink = state.isWikilink,
                        onClick = {
                            haptics.tick()
                            onSelectSuggestion(suggestion)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AutocompleteSuggestionPill(
    value: String,
    isWikilink: Boolean,
    onClick: () -> Unit
) {
    val label = if (isWikilink) {
        value
    } else {
        stringResource(R.string.notes_autocomplete_tag_pill, value)
    }
    val accessibilityLabel = stringResource(
        if (isWikilink) {
            R.string.notes_autocomplete_insert_wikilink
        } else {
            R.string.notes_autocomplete_insert_tag
        },
        value
    )
    val accentInk = PharosTheme.colors.accentInk

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = AutocompleteBarHeight)
            .clickable(
                role = Role.Button,
                onClick = onClick
            )
            .padding(vertical = PharosSpacing.xxs)
            .semantics { contentDescription = accessibilityLabel },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .heightIn(min = SuggestionPillHeight)
                .widthIn(max = SuggestionPillMaxWidth)
                .clip(PillShape),
            shape = PillShape,
            color = PharosTheme.colors.accentSoft,
            border = BorderStroke(HairlineWidth, accentInk.copy(alpha = PILL_BORDER_ALPHA)),
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isWikilink) Icons.Rounded.Link else Icons.Rounded.Tag,
                    contentDescription = null,
                    tint = accentInk,
                    modifier = Modifier.size(SuggestionIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun filterWikilinkSuggestions(
    notes: List<NoteItem>,
    currentNoteId: Long,
    query: String
): List<String> {
    val normalizedQuery = query.trim().lowercase(Locale.ROOT)
    val eligible = notes
        .asSequence()
        .filter { !it.isTrashed && it.id != currentNoteId && it.title.isNotBlank() }
        .distinctBy { it.title.trim().lowercase(Locale.ROOT) }
        .filter { note ->
            normalizedQuery.isEmpty() ||
                note.title.trim().lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        .toList()

    val ranked = if (normalizedQuery.isEmpty()) {
        eligible.sortedWith(
            compareByDescending<NoteItem> { it.updatedAtMillis }
                .thenBy { it.title.trim().lowercase(Locale.ROOT) }
        )
    } else {
        eligible.sortedWith(
            compareBy<NoteItem> { !it.title.trim().lowercase(Locale.ROOT).startsWith(normalizedQuery) }
                .thenByDescending { it.updatedAtMillis }
                .thenBy { it.title.trim().lowercase(Locale.ROOT) }
        )
    }

    return ranked.take(MAX_SUGGESTIONS).map { it.title.trim() }
}

private fun filterTagSuggestions(
    tags: List<String>,
    query: String
): List<String> {
    val normalizedQuery = query.trim().removePrefix("#").lowercase(Locale.ROOT)
    val eligible = tags
        .asSequence()
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.ROOT) }
        .filter { tag ->
            normalizedQuery.isEmpty() ||
                tag.lowercase(Locale.ROOT).contains(normalizedQuery)
        }
        .toList()

    val ranked = if (normalizedQuery.isEmpty()) {
        eligible.sortedBy { it.lowercase(Locale.ROOT) }
    } else {
        eligible.sortedWith(
            compareBy<String> { !it.lowercase(Locale.ROOT).startsWith(normalizedQuery) }
                .thenBy { it.lowercase(Locale.ROOT) }
        )
    }

    return ranked.take(MAX_SUGGESTIONS)
}
