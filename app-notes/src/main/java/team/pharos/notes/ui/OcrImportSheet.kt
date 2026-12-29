package team.pharos.notes.ui

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.ocr.OfflineOcrEngine

private const val IMAGE_MIME_FILTER = "image/*"
private const val ACTION_DEBOUNCE_MS = 350L
private const val MAX_RECOGNIZED_TEXT_LENGTH = 65_536
private const val ERROR_ICON_CONTAINER_ALPHA = 0.12f

private val HairlineWidth = 0.5.dp
private val StatusBadgeSize = 52.dp
private val StatusBadgeIconSize = 24.dp
private val ButtonIconSize = 18.dp
private val NoteIconSize = 18.dp
private val ProgressTrackHeight = 4.dp
private val PreviewFieldMinHeight = 148.dp
private val PreviewFieldMaxHeight = 280.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)

internal enum class OcrPrivacyAction {
    PROCEED_PICKER,
    REQUIRE_ARCA_CONFIRMATION,
}

internal fun resolveOcrPrivacyAction(
    openAttachmentsOnlyInArca: Boolean,
    userConfirmedForSession: Boolean,
): OcrPrivacyAction = if (openAttachmentsOnlyInArca && !userConfirmedForSession) {
    OcrPrivacyAction.REQUIRE_ARCA_CONFIRMATION
} else {
    OcrPrivacyAction.PROCEED_PICKER
}

private enum class OcrErrorKind {
    IMAGE_TOO_LARGE,
    UNREADABLE_IMAGE,
    PICKER_UNAVAILABLE,
    RECOGNITION_FAILED,
}

private sealed interface OcrSheetState {
    data object Ready : OcrSheetState
    data object Recognizing : OcrSheetState
    data object Preview : OcrSheetState
    data object EmptyResult : OcrSheetState
    data class Error(val kind: OcrErrorKind) : OcrSheetState
}

/**
 * Modal bottom sheet body for 100% offline text recognition from a photo or screenshot.
 *
 * Enforces an explicit per-session user confirmation gate whenever Arca-only attachment
 * isolation is active so untrusted images are never decoded silently inside the process.
 */
@Composable
fun OcrImportSheetContent(
    openAttachmentsOnlyInArca: Boolean,
    isRussian: Boolean,
    allowCreateNewNote: Boolean,
    onInsertIntoNote: (String) -> Unit,
    onCreateNewNote: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val coroutineScope = rememberCoroutineScope()

    val currentArcaOnly by rememberUpdatedState(openAttachmentsOnlyInArca)
    val currentOnInsertIntoNote by rememberUpdatedState(onInsertIntoNote)
    val currentOnCreateNewNote by rememberUpdatedState(onCreateNewNote)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    var userConfirmedForSession by rememberSaveable { mutableStateOf(false) }
    var sheetState by remember { mutableStateOf<OcrSheetState>(OcrSheetState.Ready) }
    var editableText by remember { mutableStateOf("") }
    var activeOcrJob by remember { mutableStateOf<Job?>(null) }
    var activeRunId by remember { mutableLongStateOf(0L) }
    var lastActionElapsedMs by remember { mutableLongStateOf(0L) }
    var commitDispatched by remember { mutableStateOf(false) }

    val progressFlow = remember { MutableStateFlow(0f) }
    val rawProgress by progressFlow.collectAsState()
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress.coerceIn(0f, 1f),
        label = "ocr_progress",
    )

    val runGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionElapsedMs >= ACTION_DEBOUNCE_MS) {
            lastActionElapsedMs = now
            action()
        }
    }

    val cancelActiveRecognition: () -> Unit = {
        activeRunId += 1L
        activeOcrJob?.cancel()
        activeOcrJob = null
        progressFlow.value = 0f
    }

    DisposableEffect(Unit) {
        onDispose {
            activeOcrJob?.cancel()
            activeOcrJob = null
        }
    }

    val startRecognition: (Uri) -> Unit = { uri ->
        if (resolveOcrPrivacyAction(currentArcaOnly, userConfirmedForSession) != OcrPrivacyAction.PROCEED_PICKER) {
            sheetState = OcrSheetState.Ready
        } else if (!isAllowedImageUriScheme(uri)) {
            haptics.warning()
            sheetState = OcrSheetState.Error(OcrErrorKind.UNREADABLE_IMAGE)
        } else {
            val runId = activeRunId + 1L
            activeRunId = runId
            activeOcrJob?.cancel()
            progressFlow.value = 0f
            commitDispatched = false
            sheetState = OcrSheetState.Recognizing

            val appContext = context.applicationContext ?: context
            activeOcrJob = coroutineScope.launch {
                try {
                    val result = withContext(Dispatchers.Default) {
                        OfflineOcrEngine.recognizeText(
                            context = appContext,
                            uri = uri,
                            onProgress = { value -> progressFlow.value = value.coerceIn(0f, 1f) },
                        )
                    }
                    if (activeRunId != runId) return@launch
                    result.fold(
                        onSuccess = { ocrResult ->
                            val cleaned = ocrResult.text.trim().take(MAX_RECOGNIZED_TEXT_LENGTH)
                            if (cleaned.isEmpty()) {
                                haptics.warning()
                                editableText = ""
                                sheetState = OcrSheetState.EmptyResult
                            } else {
                                haptics.confirm()
                                editableText = cleaned
                                sheetState = OcrSheetState.Preview
                            }
                        },
                        onFailure = { error ->
                            if (error is CancellationException) throw error
                            haptics.warning()
                            sheetState = OcrSheetState.Error(classifyOcrError(error))
                        },
                    )
                } catch (cancelled: CancellationException) {
                    if (activeRunId == runId && sheetState is OcrSheetState.Recognizing) {
                        sheetState = OcrSheetState.Ready
                    }
                    throw cancelled
                } finally {
                    if (activeRunId == runId) activeOcrJob = null
                }
            }
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { pickedUri ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        if (resolveOcrPrivacyAction(currentArcaOnly, userConfirmedForSession) != OcrPrivacyAction.PROCEED_PICKER) {
            return@rememberLauncherForActivityResult
        }
        startRecognition(pickedUri)
    }

    val launchPickerIfPermitted: (Boolean) -> Unit = { confirmedForSession ->
        if (resolveOcrPrivacyAction(currentArcaOnly, confirmedForSession) == OcrPrivacyAction.PROCEED_PICKER) {
            try {
                imagePickerLauncher.launch(IMAGE_MIME_FILTER)
            } catch (_: ActivityNotFoundException) {
                haptics.warning(); sheetState = OcrSheetState.Error(OcrErrorKind.PICKER_UNAVAILABLE)
            } catch (_: SecurityException) {
                haptics.warning(); sheetState = OcrSheetState.Error(OcrErrorKind.PICKER_UNAVAILABLE)
            }
        }
    }

    val pickImageGuarded: () -> Unit = { runGuarded { haptics.tick(); launchPickerIfPermitted(userConfirmedForSession) } }
    val handleDismiss: () -> Unit = { cancelActiveRecognition(); currentOnDismiss() }

    val dispatchCommittedText: ((String) -> Unit) -> Unit = { target ->
        runGuarded {
            val trimmed = editableText.trim()
            if (trimmed.isNotEmpty() && !commitDispatched) {
                commitDispatched = true
                haptics.confirm()
                target(trimmed)
            }
        }
    }

    val privacyAction = resolveOcrPrivacyAction(openAttachmentsOnlyInArca, userConfirmedForSession)

    Column(modifier = modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
        OcrSheetHeader(isRussian = isRussian, onDismiss = { runGuarded(handleDismiss) })
        HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(top = PharosSpacing.md, bottom = PharosSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md),
        ) {
            if (privacyAction == OcrPrivacyAction.REQUIRE_ARCA_CONFIRMATION) {
                ArcaPrivacyConfirmationCard(
                    isRussian = isRussian,
                    onContinue = {
                        runGuarded {
                            haptics.tick()
                            userConfirmedForSession = true
                            launchPickerIfPermitted(true)
                        }
                    },
                    onCancel = { runGuarded(handleDismiss) },
                )
            } else {
                when (val state = sheetState) {
                    OcrSheetState.Ready -> OcrStatusSection(
                        icon = Icons.Rounded.Image,
                        iconContainerColor = PharosTheme.colors.accentSoft,
                        iconTint = PharosTheme.colors.accentInk,
                        title = if (isRussian) "Выберите фото или скриншот" else "Choose a photo or screenshot",
                        description = null,
                        actionLabel = if (isRussian) "Выбрать изображение" else "Choose image",
                        actionIcon = Icons.Rounded.Image,
                        isRussian = isRussian,
                        announcePolitely = false,
                        onAction = pickImageGuarded,
                    )
                    OcrSheetState.Recognizing -> OcrRecognizingSection(
                        isRussian = isRussian,
                        rawProgress = rawProgress,
                        animatedProgress = animatedProgress,
                        onCancel = { runGuarded { haptics.tick(); cancelActiveRecognition(); sheetState = OcrSheetState.Ready } },
                    )
                    OcrSheetState.Preview -> OcrPreviewSection(
                        text = editableText,
                        isRussian = isRussian,
                        allowCreateNewNote = allowCreateNewNote,
                        commitEnabled = !commitDispatched && editableText.isNotBlank(),
                        onTextChange = { next -> editableText = next.take(MAX_RECOGNIZED_TEXT_LENGTH) },
                        onPickAnother = pickImageGuarded,
                        onInsertIntoNote = { dispatchCommittedText(currentOnInsertIntoNote) },
                        onCreateNewNote = { dispatchCommittedText(currentOnCreateNewNote) },
                    )
                    OcrSheetState.EmptyResult -> OcrStatusSection(
                        icon = Icons.AutoMirrored.Rounded.TextSnippet,
                        iconContainerColor = PharosTheme.colors.surfaceSubtle,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        title = if (isRussian) "Текст не найден" else "No text found",
                        description = if (isRussian) {
                            "На изображении не удалось распознать читаемый текст. Лучше всего подходят чёткие скриншоты и фото печатного текста при хорошем освещении."
                        } else {
                            "No readable text was detected in this image. Crisp screenshots and well-lit photos of printed text work best."
                        },
                        actionLabel = if (isRussian) "Выбрать другое фото" else "Try another image",
                        actionIcon = Icons.Rounded.Refresh,
                        isRussian = isRussian,
                        announcePolitely = true,
                        onAction = pickImageGuarded,
                    )
                    is OcrSheetState.Error -> {
                        val (title, description) = resolveErrorCopy(state.kind, isRussian)
                        OcrStatusSection(
                            icon = Icons.Rounded.ErrorOutline,
                            iconContainerColor = PharosTheme.colors.danger.copy(alpha = ERROR_ICON_CONTAINER_ALPHA),
                            iconTint = PharosTheme.colors.danger,
                            title = title,
                            description = description,
                            actionLabel = if (isRussian) "Попробовать снова" else "Try again",
                            actionIcon = Icons.Rounded.Refresh,
                            isRussian = isRussian,
                            announcePolitely = true,
                            onAction = pickImageGuarded,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrSheetHeader(isRussian: Boolean, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.screenHorizontal, end = PharosSpacing.xxs, top = PharosSpacing.xxs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (isRussian) "Текст с фото" else "Text from photo",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = if (isRussian) "Закрыть" else "Close",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ArcaPrivacyConfirmationCard(
    isRussian: Boolean,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
) {
    val title = if (isRussian) "Локальная обработка изображения" else "Local image processing"
    val body = if (isRussian) {
        "Включён режим открытия вложений только в Arca. Чтобы распознать текст, PharosNotes нужно открыть выбранное фото или скриншот локально внутри приложения — без интернета и телеметрии."
    } else {
        "Arca-only attachment mode is active. To recognize text, PharosNotes needs to decode the selected photo or screenshot locally inside the app — without internet or telemetry."
    }
    val scopeNote = if (isRussian) {
        "Подтверждение действует только в этом окне. Исходное изображение не сохраняется в заметке."
    } else {
        "This confirmation applies only to this session. The original image is not attached to your note."
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                OcrIconBadge(Icons.Rounded.Shield, PharosTheme.colors.accentSoft, PharosTheme.colors.accentInk)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(text = body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(text = scopeNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            OcrPrimaryButton(label = if (isRussian) "Продолжить" else "Continue", onClick = onContinue)
            OcrOutlinedActionButton(label = if (isRussian) "Отмена" else "Cancel", onClick = onCancel)
        }
    }
}

@Composable
private fun OcrRecognizingSection(
    isRussian: Boolean,
    rawProgress: Float,
    animatedProgress: Float,
    onCancel: () -> Unit,
) {
    val progressPercent = (rawProgress.coerceIn(0f, 1f) * 100f).roundToInt()
    val hasDeterminateProgress = rawProgress > 0f
    val trackModifier = Modifier.fillMaxWidth().height(ProgressTrackHeight).clip(RoundedCornerShape(PharosCornerRadius.pill))

    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (isRussian) "Распознаём текст…" else "Recognizing text...",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (hasDeterminateProgress) {
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(
                    text = "$progressPercent%",
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (hasDeterminateProgress) {
            LinearProgressIndicator(progress = { animatedProgress }, modifier = trackModifier, color = MaterialTheme.colorScheme.primary, trackColor = PharosTheme.colors.surfaceSubtle)
        } else {
            LinearProgressIndicator(modifier = trackModifier, color = MaterialTheme.colorScheme.primary, trackColor = PharosTheme.colors.surfaceSubtle)
        }
        Text(
            text = if (isRussian) {
                "Обработка выполняется локально на этом устройстве, без интернета и телеметрии."
            } else {
                "Processing runs locally on this device, with no internet or telemetry."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OcrOutlinedActionButton(label = if (isRussian) "Отмена" else "Cancel", onClick = onCancel)
    }
}

@Composable
private fun OcrPreviewSection(
    text: String,
    isRussian: Boolean,
    allowCreateNewNote: Boolean,
    commitEnabled: Boolean,
    onTextChange: (String) -> Unit,
    onPickAnother: () -> Unit,
    onInsertIntoNote: () -> Unit,
    onCreateNewNote: () -> Unit,
) {
    val statsSummary = remember(text, isRussian) { formatOcrTextStats(text, isRussian) }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isRussian) "Распознанный текст" else "Recognized text",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (statsSummary.isNotEmpty()) {
                    Text(
                        text = statsSummary,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            TextButton(
                onClick = onPickAnother,
                modifier = Modifier.defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(ButtonIconSize))
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = if (isRussian) "Другое фото" else "Pick another",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            placeholder = { Text(text = if (isRussian) "Проверьте и при необходимости отредактируйте текст" else "Review and edit the text if needed", maxLines = 3, overflow = TextOverflow.Ellipsis) },
            shape = ControlShape,
            minLines = 5,
            maxLines = 10,
            modifier = Modifier.fillMaxWidth().heightIn(min = PreviewFieldMinHeight, max = PreviewFieldMaxHeight),
        )

        OfflineHonestNoteBanner(isRussian = isRussian)
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        OcrPrimaryButton(
            label = if (isRussian) "Вставить в заметку" else "Insert into note",
            icon = Icons.Rounded.Add,
            enabled = commitEnabled,
            onClick = onInsertIntoNote,
        )

        if (allowCreateNewNote) {
            OcrSecondaryTonalButton(
                label = if (isRussian) "Создать заметку" else "Create note",
                icon = Icons.Rounded.PostAdd,
                enabled = commitEnabled,
                onClick = onCreateNewNote,
            )
        }
    }
}

@Composable
private fun OcrStatusSection(
    icon: ImageVector,
    iconContainerColor: Color,
    iconTint: Color,
    title: String,
    description: String?,
    actionLabel: String,
    actionIcon: ImageVector,
    isRussian: Boolean,
    announcePolitely: Boolean,
    onAction: () -> Unit,
) {
    val columnModifier = if (announcePolitely) {
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
    } else {
        Modifier.fillMaxWidth()
    }
    Column(
        modifier = columnModifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OcrIconBadge(icon, iconContainerColor, iconTint)
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!description.isNullOrEmpty()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        OfflineHonestNoteBanner(isRussian = isRussian)
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OcrPrimaryButton(label = actionLabel, icon = actionIcon, onClick = onAction)
    }
}

@Composable
private fun OfflineHonestNoteBanner(isRussian: Boolean) {
    val noteText = if (isRussian) {
        "Распознавание работает полностью офлайн на этом устройстве — без облака и телеметрии. Лучше всего подходит чёткий печатный текст и скриншоты."
    } else {
        "Recognition runs 100% offline on this device — with no cloud or telemetry. Works best with crisp printed text and screenshots."
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ControlShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp).size(NoteIconSize),
            )
            Text(
                text = noteText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun OcrIconBadge(icon: ImageVector, containerColor: Color, iconTint: Color) {
    Box(
        modifier = Modifier.size(StatusBadgeSize).clip(CircleShape).background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(StatusBadgeIconSize))
    }
}

@Composable
private fun OcrPrimaryButton(
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    Button(onClick = onClick, enabled = enabled, shape = ControlShape, modifier = fullWidthTouchModifier()) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonIconSize))
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
        }
        Text(text = label, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OcrSecondaryTonalButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, enabled = enabled, shape = ControlShape, modifier = fullWidthTouchModifier()) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonIconSize))
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(text = label, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OcrOutlinedActionButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = ControlShape, modifier = fullWidthTouchModifier()) {
        Text(text = label, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

private fun fullWidthTouchModifier(): Modifier =
    Modifier.fillMaxWidth().defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)

private fun isAllowedImageUriScheme(uri: Uri): Boolean =
    uri.scheme == ContentResolver.SCHEME_CONTENT || uri.scheme == ContentResolver.SCHEME_ANDROID_RESOURCE

private val SizeLimitErrorTokens = listOf("size", "large", "limit", "exceed", "mib")

private fun classifyOcrError(error: Throwable): OcrErrorKind {
    val message = error.message.orEmpty()
    val mentionsSizeLimit = SizeLimitErrorTokens.any { message.contains(it, ignoreCase = true) }
    return when (error) {
        is OutOfMemoryError -> OcrErrorKind.IMAGE_TOO_LARGE
        is SecurityException, is FileNotFoundException -> OcrErrorKind.UNREADABLE_IMAGE
        is IllegalArgumentException, is IOException -> if (mentionsSizeLimit) OcrErrorKind.IMAGE_TOO_LARGE else OcrErrorKind.UNREADABLE_IMAGE
        else -> OcrErrorKind.RECOGNITION_FAILED
    }
}

private fun resolveErrorCopy(kind: OcrErrorKind, isRussian: Boolean): Pair<String, String> = when (kind) {
    OcrErrorKind.IMAGE_TOO_LARGE -> if (isRussian) {
        "Изображение слишком большое" to "Файл превышает допустимый размер для локальной обработки. Попробуйте скриншот или фото меньшего размера."
    } else {
        "Image is too large" to "This file exceeds the safe size limit for local processing. Try a screenshot or a smaller photo."
    }
    OcrErrorKind.UNREADABLE_IMAGE -> if (isRussian) {
        "Не удалось открыть изображение" to "Файл повреждён, недоступен или имеет неподдерживаемый формат. Попробуйте выбрать другое изображение."
    } else {
        "Could not read image" to "The file appears damaged, unavailable, or uses an unsupported format. Try selecting another image."
    }
    OcrErrorKind.PICKER_UNAVAILABLE -> if (isRussian) {
        "Не удалось открыть выбор фото" to "На устройстве не найдено приложение для выбора изображений."
    } else {
        "Image picker unavailable" to "No app was found on this device to pick an image."
    }
    OcrErrorKind.RECOGNITION_FAILED -> if (isRussian) {
        "Не удалось распознать текст" to "Во время локальной обработки произошла ошибка. Попробуйте ещё раз или выберите более чёткое изображение."
    } else {
        "Could not recognize text" to "Something went wrong during local processing. Try again or choose a clearer image."
    }
}

private fun formatOcrTextStats(text: String, isRussian: Boolean): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    val lineCount = trimmed.lineSequence().count { it.isNotBlank() }.coerceAtLeast(1)
    val charCount = trimmed.length
    return if (isRussian) {
        "${formatRussianCount(lineCount, "строка", "строки", "строк")} · ${formatRussianCount(charCount, "символ", "символа", "символов")}"
    } else {
        val lines = if (lineCount == 1) "1 line" else "$lineCount lines"
        val chars = if (charCount == 1) "1 character" else "$charCount characters"
        "$lines · $chars"
    }
}

private fun formatRussianCount(count: Int, singular: String, few: String, many: String): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val noun = when {
        mod100 in 11..14 -> many
        mod10 == 1 -> singular
        mod10 in 2..4 -> few
        else -> many
    }
    return "$count $noun"
}
