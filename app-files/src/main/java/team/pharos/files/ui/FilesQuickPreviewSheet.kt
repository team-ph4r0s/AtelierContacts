package team.pharos.files.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileTransferTask
import team.pharos.files.core.TransferKind
import team.pharos.files.core.TransferStatus
import team.pharos.files.data.TrashEntry

const val MAX_QUICK_PREVIEW_TEXT_BYTES = 256L * 1024L
const val MAX_QUICK_PREVIEW_IMAGE_DIM_PX = 2048

private const val PREVIEW_READ_CHUNK_BYTES = 16 * 1024
private const val MAX_PREVIEW_IMAGE_SOURCE_BYTES = 50L * 1024L * 1024L
private const val MAX_PREVIEW_IMAGE_PIXELS =
    MAX_QUICK_PREVIEW_IMAGE_DIM_PX.toLong() * MAX_QUICK_PREVIEW_IMAGE_DIM_PX.toLong()
private const val MAX_IMAGE_SAMPLE_SIZE = 256
private const val COPY_FEEDBACK_DURATION_MS = 1800L
private const val TRANSFER_PROGRESS_ANIM_MS = 220
private const val MAX_VISIBLE_TRANSFER_CARDS = 3
private const val PREVIEW_SOFT_TINT_ALPHA = 0.12f
private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L

private val PreviewHairlineWidth = 0.5.dp
private val PreviewHeaderIconPlate = 44.dp
private val TransferIconPlateSize = 34.dp
private val TrashIconPlateSize = 40.dp
private val PreviewActionMinWidth = 68.dp
private val PreviewActionMinHeight = 52.dp
private val TrashHeaderMinHeight = 56.dp
private val TrashListBottomPadding = 88.dp

private val QUICK_PREVIEW_TEXT_EXTENSIONS = setOf(
    "txt", "md", "log", "json", "xml", "yaml", "yml", "csv",
    "kt", "java", "py", "js", "ts", "html", "css", "sh",
    "ini", "conf", "properties", "toml", "gradle", "sql"
)

private val QUICK_PREVIEW_CODE_EXTENSIONS = setOf(
    "json", "xml", "yaml", "yml", "kt", "java", "py", "js", "ts",
    "html", "css", "sh", "ini", "conf", "properties", "toml", "gradle", "sql"
)

private val QUICK_PREVIEW_IMAGE_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "bmp"
)

private val QUICK_PREVIEW_EXIF_EXTENSIONS = setOf("jpg", "jpeg", "webp")

private val QUICK_PREVIEW_ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")

private val QUICK_PREVIEW_BLOCKED_EXTENSIONS = setOf(
    "pdf", "apk", "aab", "zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz", "phvault",
    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf",
    "svg", "heic", "heif", "tif", "tiff", "raw", "dng",
    "mp3", "wav", "flac", "ogg", "m4a", "aac", "opus",
    "mp4", "mkv", "webm", "mov", "avi", "3gp",
    "exe", "bin", "so", "dex", "jar", "class", "db", "sqlite", "vcf", "ics"
)

private val QUICK_PREVIEW_IMAGE_MIME_TYPES = setOf(
    "image/jpeg",
    "image/jpg",
    "image/png",
    "image/webp",
    "image/gif",
    "image/bmp",
    "image/x-ms-bmp"
)

private val QUICK_PREVIEW_TEXT_MIME_TYPES = setOf(
    "application/json",
    "application/xml",
    "application/yaml",
    "application/x-yaml",
    "application/toml",
    "application/javascript",
    "application/x-javascript",
    "application/x-sh",
    "application/sql"
)

enum class QuickPreviewKind {
    TEXT,
    IMAGE,
    UNSUPPORTED
}

fun classifyQuickPreviewKind(fileName: String, mimeType: String = ""): QuickPreviewKind {
    val ext = extractPreviewExtension(fileName)
    if (ext in QUICK_PREVIEW_TEXT_EXTENSIONS) return QuickPreviewKind.TEXT
    if (ext in QUICK_PREVIEW_IMAGE_EXTENSIONS) return QuickPreviewKind.IMAGE
    if (ext in QUICK_PREVIEW_BLOCKED_EXTENSIONS) return QuickPreviewKind.UNSUPPORTED

    val normalizedMime = mimeType.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
    if (normalizedMime.isEmpty()) return QuickPreviewKind.UNSUPPORTED
    if (normalizedMime in QUICK_PREVIEW_IMAGE_MIME_TYPES) return QuickPreviewKind.IMAGE
    if (normalizedMime in QUICK_PREVIEW_TEXT_MIME_TYPES ||
        (normalizedMime.startsWith("text/") &&
            normalizedMime != "text/vcard" &&
            normalizedMime != "text/x-vcard" &&
            normalizedMime != "text/calendar")
    ) {
        return QuickPreviewKind.TEXT
    }
    return QuickPreviewKind.UNSUPPORTED
}

fun readBoundedPreviewText(
    file: File,
    maxBytes: Long = MAX_QUICK_PREVIEW_TEXT_BYTES
): Pair<String, Boolean> {
    require(maxBytes >= 0L) { "maxBytes must be non-negative" }
    if (!file.exists() || !file.isFile) {
        throw IOException("File is not available for preview")
    }
    if (Files.isSymbolicLink(file.toPath())) {
        throw IOException("Symbolic links are not supported for preview")
    }
    val effectiveLimit = maxBytes.coerceAtMost(Int.MAX_VALUE.toLong() - 1L).toInt()
    if (effectiveLimit == 0) {
        FileInputStream(file).use { input ->
            val hasMore = input.read() != -1
            return "" to hasMore
        }
    }

    val chunk = ByteArray(minOf(PREVIEW_READ_CHUNK_BYTES, effectiveLimit + 1))
    val out = ByteArrayOutputStream(minOf(effectiveLimit, PREVIEW_READ_CHUNK_BYTES))
    var totalRead = 0
    var wasTruncated = false

    FileInputStream(file).use { input ->
        while (totalRead <= effectiveLimit) {
            val remaining = (effectiveLimit + 1) - totalRead
            val toRead = minOf(chunk.size, remaining)
            val read = input.read(chunk, 0, toRead)
            if (read <= 0) break
            val usable = minOf(read, effectiveLimit - totalRead)
            if (usable > 0) {
                out.write(chunk, 0, usable)
            }
            totalRead += read
            if (totalRead > effectiveLimit) {
                wasTruncated = true
                break
            }
        }
    }

    val bytes = out.toByteArray()
    val safeLength = if (wasTruncated) {
        trimIncompleteTrailingUtf8Sequence(bytes, bytes.size)
    } else {
        bytes.size
    }
    val decoded = decodeUtf8Safely(bytes, safeLength)
    return decoded to wasTruncated
}

private fun trimIncompleteTrailingUtf8Sequence(bytes: ByteArray, length: Int): Int {
    if (length <= 0) return 0
    var index = length - 1
    var continuationCount = 0
    while (index >= 0 && (bytes[index].toInt() and 0xC0) == 0x80) {
        continuationCount++
        if (continuationCount > 3) return length
        index--
    }
    if (index < 0) return length

    val lead = bytes[index].toInt() and 0xFF
    val expectedLength = when {
        (lead and 0x80) == 0x00 -> 1
        (lead and 0xE0) == 0xC0 -> 2
        (lead and 0xF0) == 0xE0 -> 3
        (lead and 0xF8) == 0xF0 -> 4
        else -> return length
    }
    val availableLength = length - index
    return if (availableLength < expectedLength) index else length
}

private fun decodeUtf8Safely(bytes: ByteArray, length: Int): String {
    if (length <= 0) return ""
    val decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    return decoder.decode(ByteBuffer.wrap(bytes, 0, length)).toString()
}

private fun extractPreviewExtension(nameOrPath: String): String {
    val trimmed = nameOrPath.trim()
    if (trimmed.isEmpty()) return ""
    val slash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    val base = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
    val dot = base.lastIndexOf('.')
    if (dot <= 0 || dot >= base.lastIndex) return ""
    return base.substring(dot + 1).lowercase(Locale.ROOT)
}

private sealed interface TextPreviewState {
    data object Loading : TextPreviewState
    data class Ready(val text: String, val wasTruncated: Boolean) : TextPreviewState
    data object Failed : TextPreviewState
}

private sealed interface ImagePreviewState {
    data object Loading : ImagePreviewState
    data class Ready(val bitmap: Bitmap, val width: Int, val height: Int) : ImagePreviewState
    data object Failed : ImagePreviewState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesQuickPreviewSheet(
    entry: FileEntry,
    isRu: Boolean,
    onOpenInArca: (FileEntry) -> Unit,
    onShare: (FileEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val locale = rememberPreviewLocale(isRu)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewKind = remember(entry.name, entry.mimeType) {
        classifyQuickPreviewKind(entry.name, entry.mimeType)
    }

    var textState by remember(entry.path, entry.lastModifiedMillis, entry.sizeBytes) {
        mutableStateOf<TextPreviewState>(TextPreviewState.Loading)
    }
    var imageState by remember(entry.path, entry.lastModifiedMillis, entry.sizeBytes) {
        mutableStateOf<ImagePreviewState>(ImagePreviewState.Loading)
    }
    var copiedFeedback by remember(entry.path) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(COPY_FEEDBACK_DURATION_MS)
            copiedFeedback = false
        }
    }

    LaunchedEffect(entry.path, entry.lastModifiedMillis, entry.sizeBytes, previewKind) {
        if (previewKind == QuickPreviewKind.TEXT) {
            textState = TextPreviewState.Loading
            val loaded = try {
                withContext(Dispatchers.IO) {
                    val (content, truncated) = readBoundedPreviewText(
                        file = File(entry.path),
                        maxBytes = MAX_QUICK_PREVIEW_TEXT_BYTES
                    )
                    TextPreviewState.Ready(text = content, wasTruncated = truncated)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TextPreviewState.Failed
            } catch (_: OutOfMemoryError) {
                TextPreviewState.Failed
            }
            if (isActive) {
                textState = loaded
            }
        }
    }

    LaunchedEffect(entry.path, entry.lastModifiedMillis, entry.sizeBytes, previewKind) {
        if (previewKind == QuickPreviewKind.IMAGE) {
            imageState = ImagePreviewState.Loading
            val decoded = try {
                withContext(Dispatchers.IO) {
                    decodeDownsampledPreviewBitmap(entry.path, MAX_QUICK_PREVIEW_IMAGE_DIM_PX)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            if (!isActive) {
                decoded?.let { if (!it.isRecycled) it.recycle() }
            } else if (decoded != null) {
                imageState = ImagePreviewState.Ready(
                    bitmap = decoded,
                    width = decoded.width,
                    height = decoded.height
                )
            } else {
                imageState = ImagePreviewState.Failed
            }
        }
    }

    val activeBitmap = (imageState as? ImagePreviewState.Ready)?.bitmap
    DisposableEffect(activeBitmap) {
        onDispose {
            if (activeBitmap != null && !activeBitmap.isRecycled) {
                activeBitmap.recycle()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(bottom = PharosSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            QuickPreviewHeader(
                entry = entry,
                previewKind = previewKind,
                locale = locale,
                isRu = isRu,
                onDismiss = {
                    haptics.tick()
                    onDismiss()
                }
            )

            when (previewKind) {
                QuickPreviewKind.TEXT -> TextPreviewBody(
                    state = textState,
                    isRu = isRu,
                    copiedFeedback = copiedFeedback,
                    onCopyText = { content ->
                        copyPreviewTextToClipboard(context, entry.name, content)
                        haptics.tick()
                        copiedFeedback = true
                    }
                )

                QuickPreviewKind.IMAGE -> ImagePreviewBody(
                    entryName = entry.name,
                    state = imageState,
                    isRu = isRu
                )

                QuickPreviewKind.UNSUPPORTED -> UnsupportedPreviewBody(isRu = isRu)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Button(
                    onClick = {
                        haptics.tick()
                        onOpenInArca(entry)
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = previewText(isRu, "Открыть в Arca", "Open in Arca"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptics.tick()
                        onShare(entry)
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    border = BorderStroke(PreviewHairlineWidth, PharosTheme.colors.hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = previewText(isRu, "Поделиться", "Share"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickPreviewHeader(
    entry: FileEntry,
    previewKind: QuickPreviewKind,
    locale: Locale,
    isRu: Boolean,
    onDismiss: () -> Unit
) {
    val colors = PharosTheme.colors
    val ext = remember(entry.name) { extractPreviewExtension(entry.name) }
    val sizeText = remember(entry.sizeBytes, locale) {
        SafFileHelper.formatFileSize(entry.sizeBytes, locale)
    }
    val typeBadge = remember(ext, entry.mimeType) {
        ext.uppercase(Locale.ROOT).ifBlank {
            entry.mimeType
                .substringBefore(';')
                .trim()
                .substringAfter('/', missingDelimiterValue = "")
                .uppercase(Locale.ROOT)
        }
    }
    val subtitle = remember(sizeText, typeBadge) {
        if (typeBadge.isNotBlank()) "$sizeText · $typeBadge" else sizeText
    }

    val (icon, tint, plate) = when {
        ext == "phvault" -> Triple(
            Icons.Rounded.Lock,
            colors.warning,
            colors.warning.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
        ext == "pdf" -> Triple(
            Icons.Rounded.PictureAsPdf,
            colors.danger,
            colors.danger.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
        ext in QUICK_PREVIEW_ARCHIVE_EXTENSIONS -> Triple(
            Icons.Rounded.FolderZip,
            colors.accentInk,
            colors.surfaceSubtle
        )
        previewKind == QuickPreviewKind.IMAGE -> Triple(
            Icons.Rounded.Image,
            colors.accentInk,
            colors.accentSoft
        )
        previewKind == QuickPreviewKind.TEXT && ext in QUICK_PREVIEW_CODE_EXTENSIONS -> Triple(
            Icons.Rounded.Code,
            colors.accentInk,
            colors.surfaceSubtle
        )
        previewKind == QuickPreviewKind.TEXT -> Triple(
            Icons.Rounded.Description,
            colors.accentInk,
            colors.surfaceSubtle
        )
        else -> Triple(
            Icons.AutoMirrored.Rounded.InsertDriveFile,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(PreviewHeaderIconPlate)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .background(plate),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = previewText(isRu, "Закрыть", "Close"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun TextPreviewBody(
    state: TextPreviewState,
    isRu: Boolean,
    copiedFeedback: Boolean,
    onCopyText: (String) -> Unit
) {
    val colors = PharosTheme.colors
    when (state) {
        TextPreviewState.Loading -> {
            PreviewPlaceholderBox {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        TextPreviewState.Failed -> {
            PreviewPlaceholderBox {
                Text(
                    text = previewText(
                        isRu,
                        "Не удалось прочитать файл для быстрого просмотра. Откройте его в Arca.",
                        "Could not read this file for quick preview. Open it in Arca."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        is TextPreviewState.Ready -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                if (state.text.isEmpty()) {
                    PreviewPlaceholderBox {
                        Text(
                            text = previewText(isRu, "Файл пуст", "File is empty"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = previewText(isRu, "Текст", "Text"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { onCopyText(state.text) },
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (copiedFeedback) {
                                    previewText(isRu, "Скопировано", "Copied")
                                } else {
                                    previewText(isRu, "Копировать текст", "Copy text")
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        color = colors.surfaceSubtle,
                        border = BorderStroke(PreviewHairlineWidth, colors.hairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 320.dp)
                    ) {
                        val scrollState = rememberScrollState()
                        SelectionContainer {
                            Text(
                                text = state.text,
                                style = PharosTextStyles.monoCode,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(scrollState)
                                    .padding(PharosSpacing.sm)
                            )
                        }
                    }

                    if (state.wasTruncated) {
                        Text(
                            text = previewText(
                                isRu,
                                "Показаны первые 256 КБ файла. Откройте в Arca для полного просмотра.",
                                "Showing the first 256 KB. Open in Arca to view the full file."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImagePreviewBody(
    entryName: String,
    state: ImagePreviewState,
    isRu: Boolean
) {
    val colors = PharosTheme.colors
    when (state) {
        ImagePreviewState.Loading -> {
            PreviewPlaceholderBox {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        ImagePreviewState.Failed -> {
            PreviewPlaceholderBox {
                Text(
                    text = previewText(
                        isRu,
                        "Не удалось отобразить изображение. Откройте его в Arca.",
                        "Could not render this image. Open it in Arca."
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }

        is ImagePreviewState.Ready -> {
            val bitmap = state.bitmap
            if (bitmap.isRecycled) {
                PreviewPlaceholderBox {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        color = colors.surfaceSubtle,
                        border = BorderStroke(PreviewHairlineWidth, colors.hairline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 360.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(PharosSpacing.xs),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = entryName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 160.dp, max = 340.dp)
                            )
                        }
                    }

                    Text(
                        text = "${state.width} × ${state.height}",
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun UnsupportedPreviewBody(isRu: Boolean) {
    val colors = PharosTheme.colors
    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = colors.surfaceSubtle,
        border = BorderStroke(PreviewHairlineWidth, colors.hairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.lg, vertical = PharosSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(colors.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = colors.accentInk,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = previewText(isRu, "Предпросмотр недоступен", "Preview unavailable"),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = previewText(
                    isRu,
                    "Этот формат не отображается во встроенном просмотре. Вы можете безопасно открыть файл в Arca.",
                    "This file format is not shown in quick preview. You can open it safely in Arca."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PreviewPlaceholderBox(content: @Composable () -> Unit) {
    val colors = PharosTheme.colors
    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = colors.surfaceSubtle,
        border = BorderStroke(PreviewHairlineWidth, colors.hairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 148.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.lg),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@Composable
fun FilesTransferBanner(
    tasks: List<FileTransferTask>,
    isRu: Boolean,
    onCancelTask: (String) -> Unit,
    onDismissTask: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (tasks.isEmpty()) return

    val locale = rememberPreviewLocale(isRu)
    val orderedTasks = remember(tasks) {
        val running = tasks.filter { it.status == TransferStatus.RUNNING }
        val finished = tasks.filterNot { it.status == TransferStatus.RUNNING }.asReversed()
        (running + finished)
    }
    val visibleTasks = remember(orderedTasks) { orderedTasks.take(MAX_VISIBLE_TRANSFER_CARDS) }
    val hiddenCount = (orderedTasks.size - visibleTasks.size).coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        visibleTasks.forEach { task ->
            TransferTaskRowCard(
                task = task,
                isRu = isRu,
                locale = locale,
                onCancel = { onCancelTask(task.id) },
                onDismiss = { onDismissTask(task.id) }
            )
        }
        if (hiddenCount > 0) {
            Text(
                text = previewText(
                    isRu,
                    "Ещё операций в очереди: $hiddenCount",
                    "$hiddenCount more operations in queue"
                ),
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
            )
        }
    }
}

@Composable
private fun TransferTaskRowCard(
    task: FileTransferTask,
    isRu: Boolean,
    locale: Locale,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = PharosTheme.colors
    val haptics = rememberPharosHaptics()
    val isRunning = task.status == TransferStatus.RUNNING
    val isDeterminate = task.bytesTotal > 0L || task.totalItems > 0
    val animatedProgress by animateFloatAsState(
        targetValue = task.progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = TRANSFER_PROGRESS_ANIM_MS),
        label = "transfer_progress_${task.id}"
    )

    val (icon, iconTint, plateColor) = when (task.status) {
        TransferStatus.RUNNING -> Triple(
            iconForTransferKind(task.kind),
            colors.accentInk,
            colors.accentSoft
        )
        TransferStatus.COMPLETED -> Triple(
            Icons.Rounded.CheckCircle,
            colors.success,
            colors.success.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
        TransferStatus.CANCELLED -> Triple(
            Icons.Rounded.Close,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
        TransferStatus.FAILED -> Triple(
            Icons.Rounded.ErrorOutline,
            colors.danger,
            colors.danger.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
    }

    val titleText = task.title.ifBlank { transferKindFallbackTitle(task.kind, isRu) }
    val statusText = remember(
        task.status,
        task.completedItems,
        task.totalItems,
        task.bytesDone,
        task.bytesTotal,
        task.errorMessage,
        isRu,
        locale
    ) {
        formatTransferStatusLabel(task, isRu, locale)
    }
    val statusColor = when (task.status) {
        TransferStatus.RUNNING -> MaterialTheme.colorScheme.onSurfaceVariant
        TransferStatus.COMPLETED -> colors.success
        TransferStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        TransferStatus.FAILED -> colors.danger
    }

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(PreviewHairlineWidth, colors.hairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PharosSpacing.sm,
                    end = PharosSpacing.xxs,
                    top = PharosSpacing.xs,
                    bottom = PharosSpacing.xs
                ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(TransferIconPlateSize)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(plateColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Spacer(modifier = Modifier.width(PharosSpacing.sm))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusText,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = statusColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics {
                            if (!isRunning) liveRegion = LiveRegionMode.Polite
                        }
                    )
                }

                if (isRunning && task.isCancellable) {
                    TextButton(
                        onClick = {
                            haptics.tick()
                            onCancel()
                        },
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = previewText(isRu, "Отмена", "Cancel"),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else if (!isRunning) {
                    IconButton(
                        onClick = {
                            haptics.tick()
                            onDismiss()
                        },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = previewText(isRu, "Скрыть", "Dismiss"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isRunning) {
                if (isDeterminate) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = PharosSpacing.xs)
                            .height(3.dp)
                            .clip(RoundedCornerShape(PharosCornerRadius.pill)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = colors.surfaceSubtle
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = PharosSpacing.xs)
                            .height(3.dp)
                            .clip(RoundedCornerShape(PharosCornerRadius.pill)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = colors.surfaceSubtle
                    )
                }
            }
        }
    }
}

private fun iconForTransferKind(kind: TransferKind): ImageVector = when (kind) {
    TransferKind.COPY -> Icons.Rounded.ContentCopy
    TransferKind.MOVE -> Icons.AutoMirrored.Rounded.DriveFileMove
    TransferKind.DELETE -> Icons.Rounded.DeleteForever
    TransferKind.TRASH -> Icons.Outlined.DeleteOutline
    TransferKind.RESTORE -> Icons.Rounded.RestoreFromTrash
    TransferKind.ARCHIVE -> Icons.Outlined.Archive
    TransferKind.EXTRACT -> Icons.Rounded.Unarchive
    TransferKind.VAULT -> Icons.Rounded.Lock
}

private fun transferKindFallbackTitle(kind: TransferKind, isRu: Boolean): String = when (kind) {
    TransferKind.COPY -> previewText(isRu, "Копирование", "Copying")
    TransferKind.MOVE -> previewText(isRu, "Перемещение", "Moving")
    TransferKind.DELETE -> previewText(isRu, "Удаление", "Deleting")
    TransferKind.TRASH -> previewText(isRu, "Перемещение в корзину", "Moving to Trash")
    TransferKind.RESTORE -> previewText(isRu, "Восстановление", "Restoring")
    TransferKind.ARCHIVE -> previewText(isRu, "Создание архива", "Creating archive")
    TransferKind.EXTRACT -> previewText(isRu, "Распаковка", "Extracting")
    TransferKind.VAULT -> previewText(isRu, "Шифрование сейфа", "Encrypting vault")
}

private fun formatTransferStatusLabel(
    task: FileTransferTask,
    isRu: Boolean,
    locale: Locale
): String = when (task.status) {
    TransferStatus.RUNNING -> {
        val percent = (task.progressFraction * 100f).toInt().coerceIn(0, 100)
        when {
            task.bytesTotal > 0L -> {
                val doneText = SafFileHelper.formatFileSize(task.bytesDone, locale)
                val totalText = SafFileHelper.formatFileSize(task.bytesTotal, locale)
                "$doneText / $totalText · $percent%"
            }
            task.totalItems > 0 -> {
                val progressItems = if (isRu) {
                    "${task.completedItems} из ${task.totalItems}"
                } else {
                    "${task.completedItems} of ${task.totalItems}"
                }
                "$progressItems · $percent%"
            }
            else -> previewText(isRu, "Выполняется…", "In progress…")
        }
    }
    TransferStatus.COMPLETED -> previewText(isRu, "Готово", "Completed")
    TransferStatus.CANCELLED -> previewText(isRu, "Отменено", "Cancelled")
    TransferStatus.FAILED -> formatTransferErrorLabel(task.errorMessage, isRu)
}

private fun formatTransferErrorLabel(raw: String?, isRu: Boolean): String {
    val trimmed = raw?.trim().orEmpty()
    if (!isRu) {
        return trimmed.ifBlank { "Operation failed" }
    }
    return when (trimmed) {
        "Permission denied" -> "Нет доступа"
        "File not found" -> "Файл не найден"
        "Target already exists" -> "Объект с таким именем уже существует"
        "Storage operation failed" -> "Ошибка хранилища"
        "Cryptographic operation failed" -> "Ошибка шифрования"
        "Invalid operation input" -> "Некорректные данные"
        "Operation failed", "" -> "Не удалось выполнить"
        else -> "Не удалось выполнить"
    }
}

@Composable
fun FilesMultiSelectActionBar(
    selectedCount: Int,
    isRu: Boolean,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onArchive: () -> Unit,
    onVault: () -> Unit,
    onShare: () -> Unit,
    onTrash: () -> Unit,
    onProperties: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val haptics = rememberPharosHaptics()
    val scrollState = rememberScrollState()

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = PreviewHairlineWidth, color = colors.hairline)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .padding(horizontal = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        haptics.tick()
                        onClear()
                    },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = previewText(isRu, "Снять выделение", "Clear selection"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Text(
                    text = previewText(isRu, "Выбрано: $selectedCount", "Selected: $selectedCount"),
                    style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MultiSelectActionButton(
                    icon = Icons.Rounded.ContentCopy,
                    label = previewText(isRu, "Копировать", "Copy"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        haptics.tick()
                        onCopy()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                    label = previewText(isRu, "Переместить", "Move"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        haptics.tick()
                        onMove()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.Outlined.Archive,
                    label = previewText(isRu, "Архив", "Archive"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        haptics.tick()
                        onArchive()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.Rounded.Lock,
                    label = previewText(isRu, "Сейф", "Vault"),
                    tint = colors.accentInk,
                    onClick = {
                        haptics.tick()
                        onVault()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.Rounded.Share,
                    label = previewText(isRu, "Поделиться", "Share"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        haptics.tick()
                        onShare()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.Outlined.Info,
                    label = previewText(isRu, "Свойства", "Properties"),
                    tint = MaterialTheme.colorScheme.onSurface,
                    onClick = {
                        haptics.tick()
                        onProperties()
                    }
                )
                MultiSelectActionButton(
                    icon = Icons.Outlined.DeleteOutline,
                    label = previewText(isRu, "В корзину", "Trash"),
                    tint = colors.danger,
                    onClick = {
                        haptics.warning()
                        onTrash()
                    }
                )
            }
        }
    }
}

@Composable
private fun MultiSelectActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .defaultMinSize(minWidth = PreviewActionMinWidth, minHeight = PreviewActionMinHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.xs, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun FilesTrashScreen(
    entries: List<TrashEntry>,
    isRu: Boolean,
    onRestore: (TrashEntry) -> Unit,
    onDeletePermanently: (TrashEntry) -> Unit,
    onEmptyTrash: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val haptics = rememberPharosHaptics()
    val locale = rememberPreviewLocale(isRu)
    val nowMillis = remember(entries) { System.currentTimeMillis() }

    var showEmptyConfirm by remember { mutableStateOf(false) }
    var pendingDeleteEntry by remember { mutableStateOf<TrashEntry?>(null) }

    LaunchedEffect(entries) {
        if (entries.isEmpty()) {
            showEmptyConfirm = false
            pendingDeleteEntry = null
        } else {
            val targetId = pendingDeleteEntry?.id
            if (targetId != null && entries.none { it.id == targetId }) {
                pendingDeleteEntry = null
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = TrashHeaderMinHeight)
                .padding(start = PharosSpacing.xxs, end = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    haptics.tick()
                    onBack()
                },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = previewText(isRu, "Назад", "Back"),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = PharosSpacing.xxs),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = previewText(isRu, "Корзина", "Trash"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (entries.isNotEmpty()) {
                    Text(
                        text = formatTrashCountLabel(entries.size, isRu),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (entries.isNotEmpty()) {
                TextButton(
                    onClick = {
                        haptics.tick()
                        showEmptyConfirm = true
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = previewText(isRu, "Очистить корзину", "Empty trash"),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        HorizontalDivider(thickness = PreviewHairlineWidth, color = colors.hairline)

        if (entries.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Outlined.DeleteOutline,
                    title = previewText(isRu, "Корзина пуста", "Trash is empty"),
                    description = previewText(
                        isRu,
                        "Удалённые файлы хранятся здесь 30 дней, после чего удаляются автоматически.",
                        "Deleted items stay in Trash for 30 days before automatic removal."
                    ),
                    actionLabel = previewText(isRu, "Вернуться к файлам", "Back to files"),
                    onAction = {
                        haptics.tick()
                        onBack()
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = TrashListBottomPadding)
            ) {
                item(key = "trash_retention_note") {
                    Text(
                        text = previewText(
                            isRu,
                            "Объекты хранятся в корзине 30 дней, затем удаляются автоматически.",
                            "Items stay in Trash for 30 days, then are removed automatically."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = PharosSpacing.screenHorizontal,
                                vertical = PharosSpacing.sm
                            )
                    )
                    HorizontalDivider(thickness = PreviewHairlineWidth, color = colors.hairline)
                }

                items(items = entries, key = { it.id }) { entry ->
                    TrashEntryRow(
                        entry = entry,
                        nowMillis = nowMillis,
                        locale = locale,
                        isRu = isRu,
                        onRestore = {
                            haptics.confirm()
                            onRestore(entry)
                        },
                        onRequestPermanentDelete = {
                            haptics.tick()
                            pendingDeleteEntry = entry
                        }
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }
        }
    }

    if (showEmptyConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyConfirm = false },
            title = {
                Text(
                    text = previewText(isRu, "Очистить корзину?", "Empty trash?"),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = previewText(
                        isRu,
                        "Все объекты в корзине (${entries.size}) будут удалены навсегда. Это действие нельзя отменить.",
                        "All items in Trash (${entries.size}) will be permanently deleted. This cannot be undone."
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyConfirm = false
                        haptics.warning()
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = previewText(isRu, "Очистить", "Empty"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEmptyConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = previewText(isRu, "Отмена", "Cancel"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        )
    }

    pendingDeleteEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDeleteEntry = null },
            title = {
                Text(
                    text = previewText(isRu, "Удалить навсегда?", "Delete permanently?"),
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = previewText(
                        isRu,
                        "Объект «${entry.originalName}» будет удалён без возможности восстановления.",
                        "\"${entry.originalName}\" will be permanently deleted and cannot be recovered."
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteEntry = null
                        haptics.warning()
                        onDeletePermanently(entry)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = previewText(isRu, "Удалить навсегда", "Delete permanently"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteEntry = null },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = previewText(isRu, "Отмена", "Cancel"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrashEntryRow(
    entry: TrashEntry,
    nowMillis: Long,
    locale: Locale,
    isRu: Boolean,
    onRestore: () -> Unit,
    onRequestPermanentDelete: () -> Unit
) {
    val colors = PharosTheme.colors
    val sizeText = remember(entry.sizeBytes, locale) {
        SafFileHelper.formatFileSize(entry.sizeBytes, locale)
    }
    val remainingLabel = remember(entry.expiresAtMillis, nowMillis, isRu) {
        formatRemainingDaysLabel(
            days = remainingDaysBeforePurge(entry.expiresAtMillis, nowMillis),
            isRu = isRu
        )
    }
    val primaryMeta = remember(entry.isDirectory, entry.sizeBytes, sizeText, isRu) {
        if (entry.isDirectory) {
            val folderLabel = previewText(isRu, "Папка", "Folder")
            if (entry.sizeBytes > 0L) "$folderLabel · $sizeText" else folderLabel
        } else {
            sizeText
        }
    }
    val subtitle = remember(primaryMeta, remainingLabel) {
        "$primaryMeta · $remainingLabel"
    }

    val (icon, iconTint, plateColor) = resolveTrashVisual(entry)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.xs
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(TrashIconPlateSize)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(plateColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.sm))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.originalName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = TrashIconPlateSize + PharosSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            FilledTonalButton(
                onClick = onRestore,
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.accentSoft,
                    contentColor = colors.accentInk
                ),
                contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.RestoreFromTrash,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = previewText(isRu, "Восстановить", "Restore"),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            TextButton(
                onClick = onRequestPermanentDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                contentPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = previewText(isRu, "Удалить навсегда", "Delete permanently"),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun resolveTrashVisual(entry: TrashEntry): Triple<ImageVector, Color, Color> {
    val colors = PharosTheme.colors
    if (entry.isDirectory) {
        return Triple(Icons.Rounded.Folder, colors.accentInk, colors.accentSoft)
    }
    val ext = extractPreviewExtension(entry.originalName)
    return when {
        ext == "phvault" -> Triple(
            Icons.Rounded.Lock,
            colors.warning,
            colors.warning.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
        ext == "pdf" -> Triple(
            Icons.Rounded.PictureAsPdf,
            colors.danger,
            colors.danger.copy(alpha = PREVIEW_SOFT_TINT_ALPHA)
        )
        ext in QUICK_PREVIEW_ARCHIVE_EXTENSIONS -> Triple(
            Icons.Rounded.FolderZip,
            colors.accentInk,
            colors.surfaceSubtle
        )
        ext in QUICK_PREVIEW_IMAGE_EXTENSIONS -> Triple(
            Icons.Rounded.Image,
            colors.accentInk,
            colors.surfaceSubtle
        )
        ext in QUICK_PREVIEW_CODE_EXTENSIONS -> Triple(
            Icons.Rounded.Code,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
        ext in QUICK_PREVIEW_TEXT_EXTENSIONS -> Triple(
            Icons.Rounded.Description,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
        else -> Triple(
            Icons.AutoMirrored.Rounded.InsertDriveFile,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
    }
}

private fun remainingDaysBeforePurge(expiresAtMillis: Long, nowMillis: Long): Int {
    val remainingMillis = (expiresAtMillis - nowMillis).coerceAtLeast(0L)
    if (remainingMillis == 0L) return 0
    return ((remainingMillis + MILLIS_PER_DAY - 1L) / MILLIS_PER_DAY).toInt()
}

private fun formatRemainingDaysLabel(days: Int, isRu: Boolean): String {
    if (days <= 0) {
        return previewText(isRu, "Удаление скоро", "Expiring soon")
    }
    if (!isRu) {
        return if (days == 1) "1 day left" else "$days days left"
    }
    val mod100 = days % 100
    val mod10 = days % 10
    return when {
        mod100 in 11..14 -> "Осталось $days дней"
        mod10 == 1 -> "Остался $days день"
        mod10 in 2..4 -> "Осталось $days дня"
        else -> "Осталось $days дней"
    }
}

private fun formatTrashCountLabel(count: Int, isRu: Boolean): String {
    if (!isRu) {
        return if (count == 1) "1 item" else "$count items"
    }
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "$count объектов"
        mod10 == 1 -> "$count объект"
        mod10 in 2..4 -> "$count объекта"
        else -> "$count объектов"
    }
}

private fun decodeDownsampledPreviewBitmap(path: String, maxDimPx: Int): Bitmap? {
    val file = File(path)
    if (!file.exists() || !file.isFile || !file.canRead()) return null
    if (Files.isSymbolicLink(file.toPath())) return null
    val sizeBytes = file.length()
    if (sizeBytes <= 0L || sizeBytes > MAX_PREVIEW_IMAGE_SOURCE_BYTES) return null

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val rawWidth = bounds.outWidth
    val rawHeight = bounds.outHeight
    if (rawWidth <= 0 || rawHeight <= 0) return null

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = computePreviewSampleSize(rawWidth, rawHeight, maxDimPx)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(path, decodeOptions) ?: return null
    val scaled = scalePreviewBitmapIfNeeded(decoded, maxDimPx)
    return applyPreviewExifOrientation(path, scaled)
}

private fun computePreviewSampleSize(rawWidth: Int, rawHeight: Int, maxDimPx: Int): Int {
    var sample = 1
    while (
        ((rawWidth / sample) > maxDimPx || (rawHeight / sample) > maxDimPx) &&
        sample < MAX_IMAGE_SAMPLE_SIZE
    ) {
        sample *= 2
    }
    while (
        (rawWidth.toLong() / sample) * (rawHeight.toLong() / sample) > MAX_PREVIEW_IMAGE_PIXELS &&
        sample < MAX_IMAGE_SAMPLE_SIZE
    ) {
        sample *= 2
    }
    return sample.coerceAtLeast(1)
}

private fun scalePreviewBitmapIfNeeded(source: Bitmap, maxDimPx: Int): Bitmap {
    val width = source.width
    val height = source.height
    if (width <= maxDimPx && height <= maxDimPx) return source
    val scale = maxDimPx.toFloat() / maxOf(width, height).toFloat()
    val targetWidth = (width * scale).toInt().coerceAtLeast(1)
    val targetHeight = (height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    if (scaled !== source) source.recycle()
    return scaled
}

private fun applyPreviewExifOrientation(path: String, source: Bitmap): Bitmap {
    if (extractPreviewExtension(path) !in QUICK_PREVIEW_EXIF_EXTENSIONS) return source
    val orientation = try {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    } catch (_: Exception) {
        return source
    }
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.preScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.preScale(-1f, 1f)
        }
        else -> return source
    }
    val rotated = try {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    } catch (_: OutOfMemoryError) {
        return source
    } catch (_: Exception) {
        return source
    }
    if (rotated !== source) source.recycle()
    return rotated
}

@Composable
private fun rememberPreviewLocale(isRu: Boolean): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration, isRu) {
        val configLocale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
        val configIsRu = configLocale.language.equals("ru", ignoreCase = true)
        when {
            isRu && configIsRu -> configLocale
            isRu -> Locale.forLanguageTag("ru")
            !isRu && !configIsRu -> configLocale
            else -> Locale.US
        }
    }
}

private fun copyPreviewTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun previewText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en
