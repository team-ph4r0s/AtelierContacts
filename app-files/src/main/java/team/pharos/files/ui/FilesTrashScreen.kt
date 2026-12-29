package team.pharos.files.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.data.TrashEntry

private const val TRASH_SOFT_TINT_ALPHA = 0.12f
private const val TRASH_MILLIS_PER_DAY = 24L * 60L * 60L * 1000L

private val TrashHairlineWidth = 0.5.dp
private val TrashHeaderMinHeight = 64.dp
private val TrashIconPlateSize = 40.dp
private val TrashListBottomPadding = 88.dp

private val TRASH_ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")
private val TRASH_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
private val TRASH_CODE_EXTENSIONS = setOf(
    "json", "xml", "yaml", "yml", "kt", "java", "py", "js", "ts",
    "html", "css", "sh", "ini", "conf", "properties", "toml", "gradle", "sql"
)
private val TRASH_TEXT_EXTENSIONS = setOf(
    "txt", "md", "log", "json", "xml", "yaml", "yml", "csv",
    "kt", "java", "py", "js", "ts", "html", "css", "sh",
    "ini", "conf", "properties", "toml", "gradle", "sql"
)

@Composable
fun FilesTrashScreen(
    entries: List<TrashEntry>,
    isRu: Boolean,
    onRestore: (TrashEntry) -> Unit,
    onDeletePermanently: (TrashEntry) -> Unit,
    onEmptyTrash: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    bannerContent: @Composable () -> Unit = {}
) {
    val colors = PharosTheme.colors
    val haptics = rememberPharosHaptics()
    val locale = rememberTrashLocale(isRu)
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
        TrashTopBar(
            entryCount = entries.size,
            onBack = {
                haptics.tick()
                onBack()
            },
            onRequestEmptyTrash = {
                haptics.tick()
                showEmptyConfirm = true
            }
        )

        HorizontalDivider(thickness = TrashHairlineWidth, color = colors.hairline)

        bannerContent()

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
                    title = stringResource(R.string.files_trash_empty_title),
                    description = stringResource(R.string.files_trash_empty_desc),
                    actionLabel = stringResource(R.string.files_trash_back_to_files),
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
                item(key = "trash_retention_note", contentType = "retention_note") {
                    Text(
                        text = stringResource(R.string.files_trash_retention_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = PharosSpacing.screenHorizontal,
                                vertical = PharosSpacing.sm
                            )
                    )
                    HorizontalDivider(thickness = TrashHairlineWidth, color = colors.hairline)
                }

                items(
                    items = entries,
                    key = { it.id },
                    contentType = { if (it.isDirectory) "trash_dir_row" else "trash_file_row" }
                ) { entry ->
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
        TrashEmptyConfirmDialog(
            entryCount = entries.size,
            onDismiss = { showEmptyConfirm = false },
            onConfirm = {
                showEmptyConfirm = false
                haptics.warning()
                onEmptyTrash()
            }
        )
    }

    pendingDeleteEntry?.let { entry ->
        TrashDeleteForeverDialog(
            entryName = entry.originalName,
            onDismiss = { pendingDeleteEntry = null },
            onConfirm = {
                pendingDeleteEntry = null
                haptics.warning()
                onDeletePermanently(entry)
            }
        )
    }
}

@Composable
private fun TrashTopBar(
    entryCount: Int,
    onBack: () -> Unit,
    onRequestEmptyTrash: () -> Unit
) {
    val colors = PharosTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TrashHeaderMinHeight)
            .padding(start = PharosSpacing.xxs, end = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.files_trash_back_cd),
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
                text = stringResource(R.string.files_trash_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            if (entryCount > 0) {
                Text(
                    text = pluralStringResource(R.plurals.items_count, entryCount, entryCount),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (entryCount > 0) {
            TextButton(
                onClick = onRequestEmptyTrash,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_trash_action_empty),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TrashEmptyConfirmDialog(
    entryCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = PharosTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.files_trash_empty_confirm_title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.files_trash_empty_confirm_count_body, entryCount),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_trash_empty_confirm_action),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun TrashDeleteForeverDialog(
    entryName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = PharosTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.files_trash_delete_forever_confirm_title),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.files_trash_delete_forever_confirm_body, entryName),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.danger),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_trash_action_delete_forever),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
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
    val remainingDays = remember(entry.expiresAtMillis, nowMillis) {
        remainingDaysBeforePurge(entry.expiresAtMillis, nowMillis)
    }
    val remainingLabel = formatRemainingDaysLabel(remainingDays, isRu)
    val folderLabel = stringResource(R.string.files_detail_type_folder)
    val primaryMeta = remember(entry.isDirectory, entry.sizeBytes, sizeText, folderLabel) {
        if (entry.isDirectory) {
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
                    text = stringResource(R.string.files_trash_action_restore),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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
                    text = stringResource(R.string.files_trash_action_delete_forever),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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
    val ext = extractTrashExtension(entry.originalName)
    return when {
        ext == "phvault" -> Triple(
            Icons.Rounded.Lock,
            colors.warning,
            colors.warning.copy(alpha = TRASH_SOFT_TINT_ALPHA)
        )
        ext == "pdf" -> Triple(
            Icons.Rounded.PictureAsPdf,
            colors.danger,
            colors.danger.copy(alpha = TRASH_SOFT_TINT_ALPHA)
        )
        ext in TRASH_ARCHIVE_EXTENSIONS -> Triple(
            Icons.Rounded.FolderZip,
            colors.accentInk,
            colors.surfaceSubtle
        )
        ext in TRASH_IMAGE_EXTENSIONS -> Triple(
            Icons.Rounded.Image,
            colors.accentInk,
            colors.surfaceSubtle
        )
        ext in TRASH_CODE_EXTENSIONS -> Triple(
            Icons.Rounded.Code,
            MaterialTheme.colorScheme.onSurfaceVariant,
            colors.surfaceSubtle
        )
        ext in TRASH_TEXT_EXTENSIONS -> Triple(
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

private fun extractTrashExtension(nameOrPath: String): String {
    val trimmed = nameOrPath.trim()
    if (trimmed.isEmpty()) return ""
    val slash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    val base = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
    val dot = base.lastIndexOf('.')
    if (dot <= 0 || dot >= base.lastIndex) return ""
    return base.substring(dot + 1).lowercase(Locale.ROOT)
}

private fun remainingDaysBeforePurge(expiresAtMillis: Long, nowMillis: Long): Int {
    val remainingMillis = (expiresAtMillis - nowMillis).coerceAtLeast(0L)
    if (remainingMillis == 0L) return 0
    return ((remainingMillis + TRASH_MILLIS_PER_DAY - 1L) / TRASH_MILLIS_PER_DAY).toInt()
}

@Composable
private fun formatRemainingDaysLabel(days: Int, isRu: Boolean): String {
    if (days <= 0) {
        return stringResource(R.string.files_trash_expiring_soon)
    }
    if (!isRu) {
        val resId = if (days == 1) {
            R.string.files_trash_days_left_one
        } else {
            R.string.files_trash_days_left_many
        }
        return stringResource(resId, days)
    }
    val mod100 = days % 100
    val mod10 = days % 10
    val resId = when {
        mod100 in 11..14 -> R.string.files_trash_days_left_many
        mod10 == 1 -> R.string.files_trash_days_left_one
        mod10 in 2..4 -> R.string.files_trash_days_left_few
        else -> R.string.files_trash_days_left_many
    }
    return stringResource(resId, days)
}

@Composable
private fun rememberTrashLocale(isRu: Boolean): Locale {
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
