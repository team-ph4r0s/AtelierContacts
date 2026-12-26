package team.pharos.notes.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.ConfigurationCompat
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.media.NoteAttachmentHelper

private const val MIN_VIEWER_ZOOM = 1f
private const val MAX_VIEWER_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2f
private const val RESET_EPSILON = 1.02f
private const val MAX_VIEWER_DIMENSION_PX = 2048
private const val MAX_RAW_VIEWER_DIMENSION_PX = 32_768
private const val MAX_RAW_VIEWER_PIXELS = 64L * 1024L * 1024L
private const val ATTACHMENTS_PREFIX = "attachments/"
private const val ACTION_DEBOUNCE_MS = 350L

private val ViewerBackdropColor = Color(0xF50B0D10)
private val ViewerChromeColor = Color(0xA6000000)
private val ViewerContentColor = Color(0xFFF3F4F6)
private val ViewerSecondaryColor = Color(0xFFB5BCC4)
private val SketchPaperColor = Color(0xFFFFFFFF)

private sealed interface AttachmentLoadState {
    data object Loading : AttachmentLoadState
    data class Loaded(val bitmap: ImageBitmap) : AttachmentLoadState
    data class Error(val missing: Boolean) : AttachmentLoadState
}

/**
 * Full-screen modal Compose dialog for inspecting local photo and sketch attachments
 * with bounded off-thread decoding, pinch-to-zoom, pan, double-tap reset, and optional
 * share/delete callbacks.
 */
@Composable
fun AttachmentViewerDialog(
    attachment: NoteAttachment,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }

    val normalizedPath = remember(attachment.relativePath) {
        attachment.relativePath.trim().removePrefix(ATTACHMENTS_PREFIX)
    }
    val displayTitle = remember(title, normalizedPath, attachment.kind, isRussian) {
        resolveDisplayTitle(title, normalizedPath, attachment.kind, isRussian)
    }

    var loadState by remember(normalizedPath) {
        mutableStateOf<AttachmentLoadState>(AttachmentLoadState.Loading)
    }
    var scale by remember(normalizedPath) { mutableFloatStateOf(MIN_VIEWER_ZOOM) }
    var panOffset by remember(normalizedPath) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var lastActionElapsedMs by remember { mutableLongStateOf(0L) }

    val runGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionElapsedMs >= ACTION_DEBOUNCE_MS) {
            lastActionElapsedMs = now
            action()
        }
    }

    LaunchedEffect(normalizedPath, context) {
        loadState = AttachmentLoadState.Loading
        scale = MIN_VIEWER_ZOOM
        panOffset = Offset.Zero
        loadState = decodeAttachmentSafely(context.applicationContext ?: context, normalizedPath)
    }

    val closeLabel = if (isRussian) "Закрыть просмотр" else "Close viewer"
    val shareLabel = if (isRussian) "Поделиться вложением" else "Share attachment"
    val deleteLabel = if (isRussian) "Удалить вложение" else "Remove attachment"
    val loadingLabel = if (isRussian) "Загрузка изображения" else "Loading image"
    val resetZoomLabel = if (isRussian) "Сбросить масштаб" else "Reset zoom"
    val zoomHint = if (isRussian) {
        "Щипок — масштаб · Двойное нажатие — сброс"
    } else {
        "Pinch to zoom · Double-tap to reset"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(ViewerBackdropColor),
        ) {
            // Center media viewport
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .onSizeChanged { viewportSize = it }
                    .pointerInput(loadState) {
                        if (loadState !is AttachmentLoadState.Loaded) return@pointerInput
                        detectTapGestures(
                            onDoubleTap = {
                                haptics.tick()
                                if (scale > RESET_EPSILON) {
                                    scale = MIN_VIEWER_ZOOM
                                    panOffset = Offset.Zero
                                } else {
                                    scale = DOUBLE_TAP_ZOOM
                                    panOffset = Offset.Zero
                                }
                            },
                        )
                    }
                    .pointerInput(loadState) {
                        if (loadState !is AttachmentLoadState.Loaded) return@pointerInput
                        detectTransformGestures { centroid, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(MIN_VIEWER_ZOOM, MAX_VIEWER_ZOOM)
                            if (newScale <= RESET_EPSILON) {
                                scale = MIN_VIEWER_ZOOM
                                panOffset = Offset.Zero
                                return@detectTransformGestures
                            }
                            val effectiveZoom = if (scale > 0f) newScale / scale else 1f
                            val center = Offset(viewportSize.width / 2f, viewportSize.height / 2f)
                            val centroidFromCenter = centroid - center
                            val rawOffset = (panOffset - centroidFromCenter) * effectiveZoom +
                                centroidFromCenter + pan
                            scale = newScale
                            panOffset = clampPanOffset(rawOffset, newScale, viewportSize)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when (val state = loadState) {
                    AttachmentLoadState.Loading -> {
                        CircularProgressIndicator(
                            color = ViewerContentColor,
                            modifier = Modifier
                                .size(40.dp)
                                .semantics { contentDescription = loadingLabel },
                        )
                    }

                    is AttachmentLoadState.Loaded -> {
                        val imageModifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = panOffset.x
                                translationY = panOffset.y
                            }
                        if (attachment.kind == AttachmentKind.SKETCH) {
                            Box(
                                modifier = imageModifier
                                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxl)
                                    .background(SketchPaperColor, RoundedCornerShape(PharosCornerRadius.control)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    bitmap = state.bitmap,
                                    contentDescription = displayTitle,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        } else {
                            Image(
                                bitmap = state.bitmap,
                                contentDescription = displayTitle,
                                contentScale = ContentScale.Fit,
                                modifier = imageModifier,
                            )
                        }
                    }

                    is AttachmentLoadState.Error -> {
                        AttachmentErrorState(
                            isRussian = isRussian,
                            missing = state.missing,
                            onClose = { runGuarded(onDismiss) },
                        )
                    }
                }
            }

            // Top bar overlay
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(ViewerChromeColor)
                    .statusBarsPadding()
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { runGuarded(onDismiss) },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = closeLabel,
                        tint = ViewerContentColor,
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = PharosSpacing.xs),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = ViewerContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (scale > RESET_EPSILON && loadState is AttachmentLoadState.Loaded) {
                        Surface(
                            onClick = {
                                haptics.tick()
                                scale = MIN_VIEWER_ZOOM
                                panOffset = Offset.Zero
                            },
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .semantics { contentDescription = resetZoomLabel },
                        ) {
                            Text(
                                text = String.format(Locale.ROOT, "%.1f×", scale),
                                style = PharosTextStyles.tabularNumberCaption,
                                color = ViewerContentColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                if (onShare != null) {
                    IconButton(
                        onClick = {
                            runGuarded {
                                haptics.tick()
                                onShare()
                            }
                        },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = shareLabel,
                            tint = ViewerContentColor,
                        )
                    }
                }

                if (onDelete != null) {
                    IconButton(
                        onClick = {
                            runGuarded {
                                haptics.warning()
                                onDelete()
                            }
                        },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = deleteLabel,
                            tint = ViewerContentColor,
                        )
                    }
                }
            }

            // Subtle bottom hint when image is loaded
            if (loadState is AttachmentLoadState.Loaded) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(ViewerChromeColor)
                        .navigationBarsPadding()
                        .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = zoomHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = ViewerSecondaryColor,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentErrorState(
    isRussian: Boolean,
    missing: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val heading = when {
        missing && isRussian -> "Файл вложения не найден"
        missing -> "Attachment file not found"
        isRussian -> "Не удалось открыть изображение"
        else -> "Could not open image"
    }
    val detail = when {
        missing && isRussian -> "Возможно, файл был удалён или ещё не синхронизирован на это устройство."
        missing -> "The file may have been removed or is not yet synced to this device."
        isRussian -> "Файл повреждён или имеет неподдерживаемый формат."
        else -> "The file appears corrupted or uses an unsupported format."
    }
    val closeText = if (isRussian) "Закрыть" else "Close"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.BrokenImage,
            contentDescription = null,
            tint = ViewerSecondaryColor,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(PharosSpacing.md))
        Text(
            text = heading,
            style = MaterialTheme.typography.titleMedium,
            color = ViewerContentColor,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xs))
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = ViewerSecondaryColor,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(PharosSpacing.lg))
        OutlinedButton(
            onClick = onClose,
            shape = RoundedCornerShape(PharosCornerRadius.control),
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        ) {
            Text(text = closeText, color = ViewerContentColor)
        }
    }
}

private fun resolveDisplayTitle(
    explicitTitle: String?,
    normalizedPath: String,
    kind: AttachmentKind,
    isRussian: Boolean,
): String {
    val trimmedTitle = explicitTitle?.trim().orEmpty()
    if (trimmedTitle.isNotEmpty()) return trimmedTitle
    val fileName = normalizedPath.substringAfterLast('/').trim()
    if (fileName.isNotEmpty()) return fileName
    return when (kind) {
        AttachmentKind.SKETCH -> if (isRussian) "Набросок" else "Sketch"
        AttachmentKind.IMAGE -> if (isRussian) "Фото" else "Photo"
        AttachmentKind.VOICE -> if (isRussian) "Голосовая заметка" else "Voice memo"
    }
}

private fun clampPanOffset(raw: Offset, scale: Float, viewport: IntSize): Offset {
    if (viewport.width <= 0 || viewport.height <= 0 || scale <= RESET_EPSILON) {
        return Offset.Zero
    }
    val maxX = ((viewport.width * scale) - viewport.width).coerceAtLeast(0f) / 2f
    val maxY = ((viewport.height * scale) - viewport.height).coerceAtLeast(0f) / 2f
    return Offset(
        x = raw.x.coerceIn(-maxX, maxX),
        y = raw.y.coerceIn(-maxY, maxY),
    )
}

private suspend fun decodeAttachmentSafely(
    context: Context,
    normalizedPath: String,
): AttachmentLoadState = withContext(Dispatchers.IO) {
    val file = NoteAttachmentHelper.resolveContainedFile(context, normalizedPath)
        ?: return@withContext AttachmentLoadState.Error(missing = true)
    if (!file.isFile || !file.canRead() || file.length() <= 0L) {
        return@withContext AttachmentLoadState.Error(missing = true)
    }

    var decoded: Bitmap? = null
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            return@withContext AttachmentLoadState.Error(missing = false)
        }
        if (width > MAX_RAW_VIEWER_DIMENSION_PX ||
            height > MAX_RAW_VIEWER_DIMENSION_PX ||
            width.toLong() * height.toLong() > MAX_RAW_VIEWER_PIXELS
        ) {
            return@withContext AttachmentLoadState.Error(missing = false)
        }

        val sampleSize = computeSampleSize(width, height, MAX_VIEWER_DIMENSION_PX)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: return@withContext AttachmentLoadState.Error(missing = false)
        decoded = rawBitmap

        val oriented = applyExifOrientationSafely(file.absolutePath, rawBitmap)
        if (oriented !== rawBitmap) {
            rawBitmap.recycle()
            decoded = oriented
        }
        AttachmentLoadState.Loaded(oriented.asImageBitmap())
    } catch (e: CancellationException) {
        throw e
    } catch (_: OutOfMemoryError) {
        decoded?.recycle()
        AttachmentLoadState.Error(missing = false)
    } catch (_: IOException) {
        decoded?.recycle()
        AttachmentLoadState.Error(missing = false)
    } catch (_: SecurityException) {
        decoded?.recycle()
        AttachmentLoadState.Error(missing = true)
    } catch (_: IllegalArgumentException) {
        decoded?.recycle()
        AttachmentLoadState.Error(missing = false)
    }
}

private fun computeSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    var sampleSize = 1
    while (width / sampleSize > maxDimension || height / sampleSize > maxDimension) {
        sampleSize *= 2
    }
    return sampleSize
}

private fun applyExifOrientationSafely(filePath: String, source: Bitmap): Bitmap {
    if (filePath.endsWith(".png", ignoreCase = true)) return source
    val orientation = runCatching {
        ExifInterface(filePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return source
    }
    return runCatching {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }.getOrDefault(source)
}
