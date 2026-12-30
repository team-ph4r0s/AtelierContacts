package team.pharos.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.util.Locale
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry

internal sealed interface ChecksumState {
    data object Idle : ChecksumState
    data object Loading : ChecksumState
    data class Ready(val result: ChecksumResult) : ChecksumState
    data class Failed(val message: String?) : ChecksumState
}

@Composable
internal fun CreateEntrySheetContent(
    onNewFolder: () -> Unit,
    onImportFile: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = PharosSpacing.xl)
    ) {
        SheetActionRow(
            icon = Icons.Outlined.CreateNewFolder,
            label = stringResource(R.string.files_new_folder),
            onClick = onNewFolder
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        SheetActionRow(
            icon = Icons.Outlined.UploadFile,
            label = stringResource(R.string.files_import_file),
            onClick = onImportFile
        )
    }
}

@Composable
internal fun FilePropertiesSheetContent(
    entry: FileEntry,
    workspaceRootPath: String,
    locale: Locale,
    isRu: Boolean,
    dateFormatters: FileDateFormatters,
    checksumState: ChecksumState,
    onOpenFolder: () -> Unit,
    onShare: () -> Unit,
    onOpenInArca: (() -> Unit)?,
    onOpenInPharosApp: (() -> Unit)?,
    onUploadToRemote: (() -> Unit)?,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onExtract: () -> Unit,
    onComputeChecksums: () -> Unit,
    onCopyChecksum: (label: String, value: String) -> Unit,
    onDelete: () -> Unit
) {
    val visual = resolveEntryVisual(entry)
    val canExtract = !entry.isDirectory && isExtractableArchive(entry.name)
    val formattedSize = remember(entry.sizeBytes, locale) {
        SafFileHelper.formatFileSize(entry.sizeBytes, locale)
    }
    val primaryMeta = formatEntryPrimaryMeta(entry, locale)
    val fullModifiedDate = remember(entry.lastModifiedMillis, dateFormatters) {
        formatFullDateTime(entry.lastModifiedMillis, dateFormatters)
    }
    val exactBytes = remember(entry.sizeBytes, locale) {
        NumberFormat.getIntegerInstance(locale).format(entry.sizeBytes.coerceAtLeast(0L))
    }
    val typeLabel = if (entry.isDirectory) {
        stringResource(R.string.files_detail_type_folder)
    } else if (isEncryptedVault(entry.name)) {
        stringResource(R.string.files_encrypted_badge)
    } else {
        remember(entry.name, entry.mimeType) {
            entry.mimeType.ifBlank { extensionOf(entry.name).uppercase(Locale.ROOT) }.ifBlank { "—" }
        }
    }
    val relativeLocation = remember(entry.path, workspaceRootPath) {
        formatRelativeParent(entry.path, workspaceRootPath)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(visual.plateColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = null,
                    tint = visual.tint,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                val hiddenLabel = if (entry.isHidden) stringResource(R.string.files_hidden_label) else null
                val badge = remember(primaryMeta, hiddenLabel) {
                    if (hiddenLabel != null) "$primaryMeta · $hiddenLabel" else primaryMeta
                }
                Text(
                    text = badge,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        PharosGroupedSection(title = stringResource(R.string.files_sheet_details_title)) {
            PharosListRow(
                title = stringResource(R.string.files_detail_type),
                subtitle = typeLabel
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            if (entry.isDirectory) {
                PharosListRow(
                    title = stringResource(R.string.files_detail_size),
                    subtitle = primaryMeta
                )
            } else {
                PharosListRow(
                    title = stringResource(R.string.files_detail_size),
                    subtitle = stringResource(R.string.files_detail_size_bytes, formattedSize, exactBytes)
                )
            }
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.files_detail_modified),
                subtitle = fullModifiedDate
            )
            if (relativeLocation.isNotBlank()) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = stringResource(R.string.files_detail_path),
                    subtitle = relativeLocation
                )
            }
        }

        if (!entry.isDirectory) {
            ChecksumSection(
                checksumState = checksumState,
                locale = locale,
                onCompute = onComputeChecksums,
                onCopy = onCopyChecksum
            )
        }

        PharosGroupedSection(title = stringResource(R.string.files_sheet_actions_title)) {
            if (entry.isDirectory) {
                SheetActionRow(
                    icon = Icons.Outlined.FolderOpen,
                    label = stringResource(R.string.files_action_open),
                    onClick = onOpenFolder
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            } else {
                if (onOpenInArca != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.Shield,
                        label = stringResource(R.string.files_action_open_in_arca),
                        subtitle = stringResource(R.string.files_arca_action_open_subtitle),
                        tint = PharosTheme.colors.accentInk,
                        onClick = onOpenInArca
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
                if (onOpenInPharosApp != null) {
                    val pharosAction = resolvePharosOpenAction(entry.name)
                    if (pharosAction != null) {
                        SheetActionRow(
                            icon = pharosAction.first,
                            label = stringResource(pharosAction.second),
                            tint = PharosTheme.colors.accentInk,
                            onClick = onOpenInPharosApp
                        )
                        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                    }
                }
                SheetActionRow(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.files_action_share),
                    onClick = onShare
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                if (onUploadToRemote != null) {
                    SheetActionRow(
                        icon = Icons.Outlined.CloudUpload,
                        label = stringResource(R.string.files_network_upload),
                        onClick = onUploadToRemote
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }

            if (canExtract) {
                SheetActionRow(
                    icon = Icons.Rounded.Unarchive,
                    label = stringResource(R.string.files_action_extract),
                    onClick = onExtract
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            }

            SheetActionRow(
                icon = Icons.Rounded.ContentCopy,
                label = if (isRu) "Копировать" else "Copy",
                onClick = onCopy
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.DriveFileMove,
                label = if (isRu) "Переместить" else "Move",
                onClick = onMove
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.Outlined.Edit,
                label = stringResource(R.string.files_action_rename),
                onClick = onRename
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.files_action_archive),
                onClick = onArchive
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.Outlined.DeleteOutline,
                label = stringResource(R.string.files_trash_move_to_trash),
                tint = PharosTheme.colors.danger,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun ChecksumSection(
    checksumState: ChecksumState,
    locale: Locale,
    onCompute: () -> Unit,
    onCopy: (label: String, value: String) -> Unit
) {
    val sha256Label = stringResource(R.string.files_checksum_sha256)
    val sha512Label = stringResource(R.string.files_checksum_sha512)

    PharosGroupedSection(title = stringResource(R.string.files_checksum_title)) {
        when (checksumState) {
            is ChecksumState.Idle -> {
                SheetActionRow(
                    icon = Icons.Rounded.Fingerprint,
                    label = stringResource(R.string.files_checksum_compute),
                    onClick = onCompute
                )
            }

            is ChecksumState.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = stringResource(R.string.files_checksum_computing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is ChecksumState.Ready -> {
                val formattedProcessed = remember(checksumState.result.bytesProcessed, locale) {
                    SafFileHelper.formatFileSize(checksumState.result.bytesProcessed, locale)
                }
                val processedLabel = stringResource(
                    R.string.files_checksum_bytes_processed,
                    formattedProcessed
                )
                ChecksumDigestRow(
                    label = sha256Label,
                    digest = checksumState.result.sha256,
                    onCopy = { onCopy(sha256Label, checksumState.result.sha256) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                ChecksumDigestRow(
                    label = sha512Label,
                    digest = checksumState.result.sha512,
                    onCopy = { onCopy(sha512Label, checksumState.result.sha512) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Text(
                    text = processedLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)
                )
            }

            is ChecksumState.Failed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = checksumState.message?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.files_checksum_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onCompute,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.files_checksum_retry),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChecksumDigestRow(
    label: String,
    digest: String,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = digest,
                style = PharosTextStyles.monoCode,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        IconButton(
            onClick = onCopy,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.files_checksum_copy_cd, label),
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    PharosListRow(
        title = label,
        subtitle = subtitle,
        titleColor = tint,
        leading = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        },
        onClick = onClick
    )
}
