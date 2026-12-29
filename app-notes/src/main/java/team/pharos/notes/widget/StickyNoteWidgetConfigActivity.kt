package team.pharos.notes.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable
import team.pharos.design.PharosAppAccent
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.NoteItem
import team.pharos.notes.data.NotesRepository

private val ConfigCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ConfigHairlineWidth = 0.5.dp
private val ConfigSelectedBorderWidth = 1.5.dp
private val ConfigIconPlateSize = 36.dp
private val ConfigIconSize = 18.dp
private val ConfigColorDotSize = 10.dp
private const val CONFIG_PREVIEW_MAX_LINES = 2
private const val CONFIG_PREVIEW_MAX_CHARS = 110

class StickyNoteWidgetConfigActivity : ComponentActivity() {

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        setResult(
            RESULT_CANCELED,
            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
        )
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val initialSelectedNoteId = StickyNoteWidgetProvider.loadSelectedNoteId(
            context = applicationContext,
            appWidgetId = appWidgetId,
        )

        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val designPrefs = remember(context) { PharosDesignPreferences(context) }
            val haptics = rememberPharosHaptics(enabled = designPrefs.hapticsEnabled)
            val repository = remember(context) { NotesRepository(context.applicationContext) }
            val coroutineScope = rememberCoroutineScope()

            var notes by remember { mutableStateOf<List<NoteItem>?>(null) }
            var isSaving by remember { mutableStateOf(false) }

            LaunchedEffect(repository) {
                repository.observeAllNonTrashedNotes().collect { loaded ->
                    notes = loaded
                }
            }

            PharosTheme(
                accent = PharosAppAccent.AMBER,
                mode = designPrefs.themeMode,
                dynamicColor = designPrefs.dynamicColor,
                hapticsEnabled = designPrefs.hapticsEnabled,
            ) {
                PharosPrivacyShield(enabled = designPrefs.screenProtectionEnabled)
                StickyNoteWidgetConfigScreen(
                    notes = notes,
                    selectedNoteId = initialSelectedNoteId,
                    isSaving = isSaving,
                    onBack = { finish() },
                    onSelectOption = { chosenNoteId, chosenNote ->
                        if (isSaving) return@StickyNoteWidgetConfigScreen
                        isSaving = true
                        haptics.tick()
                        coroutineScope.launch {
                            val appContext = applicationContext
                            withContext(Dispatchers.IO) {
                                StickyNoteWidgetProvider.saveSelectedNoteId(
                                    context = appContext,
                                    appWidgetId = appWidgetId,
                                    noteId = chosenNoteId,
                                )
                                val resolvedNote = if (chosenNoteId > 0L) {
                                    chosenNote ?: runCatchingCancellable {
                                        repository.getNoteById(chosenNoteId)
                                    }.getOrNull()
                                } else {
                                    runCatchingCancellable {
                                        repository.getWidgetNotes(1).firstOrNull()
                                    }.getOrNull()
                                }
                                val manager = AppWidgetManager.getInstance(appContext)
                                if (manager != null) {
                                    StickyNoteWidgetProvider.updateWidget(
                                        context = appContext,
                                        appWidgetManager = manager,
                                        appWidgetId = appWidgetId,
                                        note = resolvedNote,
                                    )
                                }
                            }
                            setResult(
                                RESULT_OK,
                                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                            )
                            finish()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun StickyNoteWidgetConfigScreen(
    notes: List<NoteItem>?,
    selectedNoteId: Long,
    isSaving: Boolean,
    onBack: () -> Unit,
    onSelectOption: (Long, NoteItem?) -> Unit,
) {
    val maskedLabel = stringResource(R.string.widget_locked_note_masked)
    val untitledLabel = stringResource(R.string.notes_list_untitled)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PharosTopBar(
                title = stringResource(R.string.widget_choose_note_title),
                onBack = onBack,
                backContentDescription = stringResource(R.string.notes_editor_back),
                showBottomHairline = true,
            )
        },
    ) { innerPadding ->
        if (notes == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            item(key = "latest_pinned_option") {
                WidgetOptionCard(
                    title = stringResource(R.string.widget_latest_pinned_option),
                    subtitle = stringResource(R.string.widget_sticky_note_desc),
                    leadingIcon = Icons.Rounded.PushPin,
                    leadingAccentColor = null,
                    isSelected = selectedNoteId == STICKY_NOTE_ID_LATEST_PINNED,
                    enabled = !isSaving,
                    onClick = { onSelectOption(STICKY_NOTE_ID_LATEST_PINNED, null) },
                )
            }

            if (notes.isEmpty()) {
                item(key = "empty_hint") {
                    Text(
                        text = stringResource(R.string.widget_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.sm),
                    )
                }
            } else {
                items(
                    items = notes,
                    key = { note -> "note_${note.id}" },
                ) { note ->
                    val isProtected = note.isLocked || note.hasEncryptedPayload
                    val (displayTitle, displayPreview) = formatWidgetNotePreview(
                        note = note,
                        maskedLockedLabel = maskedLabel,
                        untitledLabel = untitledLabel,
                        maxLines = CONFIG_PREVIEW_MAX_LINES,
                        maxChars = CONFIG_PREVIEW_MAX_CHARS,
                    )
                    val noteDotColor = if (!isProtected && note.colorArgb != 0) {
                        Color(note.colorArgb)
                    } else {
                        null
                    }
                    val icon = when {
                        isProtected -> Icons.Rounded.Lock
                        note.isPinned -> Icons.Rounded.PushPin
                        else -> Icons.Rounded.Description
                    }
                    WidgetOptionCard(
                        title = displayTitle,
                        subtitle = displayPreview.ifBlank { null },
                        leadingIcon = icon,
                        leadingAccentColor = noteDotColor,
                        isSelected = selectedNoteId == note.id,
                        enabled = !isSaving,
                        onClick = { onSelectOption(note.id, note) },
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetOptionCard(
    title: String,
    subtitle: String?,
    leadingIcon: ImageVector,
    leadingAccentColor: Color?,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val border = if (isSelected) {
        BorderStroke(ConfigSelectedBorderWidth, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(ConfigHairlineWidth, PharosTheme.colors.hairline)
    }
    val containerColor = if (isSelected) {
        PharosTheme.colors.accentSoft
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ConfigCardShape)
            .semantics { selected = isSelected }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = ConfigCardShape,
        color = containerColor,
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(ConfigIconPlateSize)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            PharosTheme.colors.surfaceSubtle
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (leadingAccentColor != null) {
                    Box(
                        modifier = Modifier
                            .size(ConfigColorDotSize)
                            .clip(CircleShape)
                            .background(leadingAccentColor),
                    )
                } else {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = if (isSelected) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(ConfigIconSize),
                    )
                }
            }

            Spacer(modifier = Modifier.width(PharosSpacing.sm))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isSelected) {
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ConfigIconSize),
                )
            }
        }
    }
}
