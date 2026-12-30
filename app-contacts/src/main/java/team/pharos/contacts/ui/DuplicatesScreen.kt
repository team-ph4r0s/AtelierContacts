package team.pharos.contacts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.common.ContactRecord
import team.pharos.common.DateTimeFormatters
import team.pharos.common.DuplicateCluster
import team.pharos.common.DuplicateDetector
import team.pharos.common.DuplicateReason
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val DUPLICATES_MIN_TOUCH_TARGET_DP = 48
internal const val CONTENT_TYPE_DUPLICATE_SAFETY_NOTE = "duplicate_safety_note"
internal const val CONTENT_TYPE_DUPLICATE_CLUSTER = "duplicate_cluster"

private const val SIDE_BY_SIDE_MIN_WIDTH_DP = 340
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val AvatarStackSize = 44.dp
private val StackedAvatarPrimarySize = 30.dp
private val StackedAvatarSecondarySize = 28.dp
private val StackedAvatarBorderWidth = 1.5.dp
private val ClusterSlotSpacing = 14.dp
private val ClusterDividerIndent = PharosSpacing.md + AvatarStackSize + ClusterSlotSpacing
private val SourceAvatarSize = 28.dp
private val SourceDetailIconSize = 14.dp
private val PreviewAvatarSize = 44.dp
private val PreviewIconSize = 18.dp
private val HintIconSize = 18.dp
private val ChevronSize = 20.dp
private val HairlineWidth = 0.5.dp
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val FullCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val TopCardShape = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val BottomCardShape = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

private const val PREFIX_SUFFIX = "suffix:"
private const val PREFIX_EMAIL = "email:"
private const val PREFIX_FUZZY = "fuzzy:"

private val GENERIC_KEYS = setOf("phone", "suffix", "email", "fuzzy")

internal data class DuplicateSourcePreview(
    val contactId: Long,
    val displayName: String,
    val phones: List<String>,
    val emails: List<String>,
    val hasExtraFields: Boolean
)

internal data class DuplicateMergeSummary(
    val sourceCount: Int,
    val keptName: String,
    val keptPhones: List<String>,
    val keptEmails: List<String>,
    val totalSourcePhones: Int,
    val totalSourceEmails: Int,
    val preservedExtraFieldCount: Int
)

internal fun duplicateClusterItemKey(cluster: DuplicateCluster, index: Int): String {
    val positiveIds = cluster.contacts
        .map(ContactRecord::id)
        .filter { it > 0L }
        .distinct()
        .sorted()
    if (positiveIds.isNotEmpty()) {
        return "dup_${cluster.reason.name}_${positiveIds.joinToString("_")}"
    }
    val sanitizedKey = cluster.key.trim().ifEmpty { "empty" }
    return "dup_${cluster.reason.name}_${sanitizedKey}_idx_$index"
}

internal fun collectUniqueMergeNames(
    contacts: List<ContactRecord>,
    preferredName: String
): List<String> {
    val ordered = linkedSetOf<String>()
    val trimmedPreferred = preferredName.trim()
    if (trimmedPreferred.isNotEmpty()) {
        ordered.add(trimmedPreferred)
    }
    contacts.forEach { contact ->
        val trimmed = contact.displayName.trim()
        if (trimmed.isNotEmpty()) {
            ordered.add(trimmed)
        }
    }
    return ordered.toList()
}

internal fun buildDuplicateSourcePreviews(
    contacts: List<ContactRecord>,
    unnamedFallback: String = ""
): List<DuplicateSourcePreview> = contacts.map { contact ->
    val formattedPhones = collectFormattedPhones(contact)
    val emails = collectUniqueEmails(contact)
    DuplicateSourcePreview(
        contactId = contact.id,
        displayName = contact.displayName.trim().ifBlank { unnamedFallback },
        phones = formattedPhones,
        emails = emails,
        hasExtraFields = countExtraFieldCategories(contact) > 0
    )
}

internal fun buildDuplicateMergeSummary(
    cluster: DuplicateCluster,
    mergedContact: ContactRecord,
    unnamedFallback: String = ""
): DuplicateMergeSummary {
    val keptName = mergedContact.displayName.trim().ifBlank { unnamedFallback }
    val keptPhones = collectFormattedPhones(mergedContact)
    val keptEmails = collectUniqueEmails(mergedContact)
    val totalSourcePhones = cluster.contacts.sumOf { contact ->
        contact.effectivePhones().count { it.number.isNotBlank() }
    }
    val totalSourceEmails = cluster.contacts.sumOf { contact ->
        contact.effectiveEmails().count { it.address.isNotBlank() }
    }
    return DuplicateMergeSummary(
        sourceCount = cluster.contacts.size,
        keptName = keptName,
        keptPhones = keptPhones,
        keptEmails = keptEmails,
        totalSourcePhones = totalSourcePhones,
        totalSourceEmails = totalSourceEmails,
        preservedExtraFieldCount = countExtraFieldCategories(mergedContact)
    )
}

internal fun shouldUseSideBySideMergePreview(
    sourceCount: Int,
    availableWidthDp: Int,
    fontScale: Float
): Boolean = sourceCount == 2 &&
    availableWidthDp >= SIDE_BY_SIDE_MIN_WIDTH_DP &&
    fontScale < LARGE_FONT_SCALE_THRESHOLD

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(
    clusters: List<DuplicateCluster>,
    onBack: () -> Unit,
    onMergeCluster: (cluster: DuplicateCluster, mergedContact: ContactRecord) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val isRussian = isRussianLocale()
    val trashTitle = stringResource(R.string.trash_title)
    var selectedCluster by remember { mutableStateOf<DuplicateCluster?>(null) }

    val activeCluster = selectedCluster?.let { current ->
        clusters.firstOrNull { candidate ->
            candidate.key == current.key &&
                candidate.reason == current.reason &&
                candidate.contacts.map(ContactRecord::id) == current.contacts.map(ContactRecord::id)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = stringResource(R.string.duplicates_title),
            subtitle = if (clusters.isNotEmpty()) clusters.size.toString() else null,
            onBack = onBack,
            backContentDescription = stringResource(R.string.detail_back)
        )

        if (clusters.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.VerifiedUser,
                    title = stringResource(R.string.duplicates_empty_title),
                    description = stringResource(R.string.duplicates_empty_desc)
                )
            }
        } else {
            val listSafetyNote = remember(isRussian, trashTitle) {
                if (isRussian) {
                    "Нажмите на группу для предпросмотра. Перед объединением снимок исходных контактов сохранится в разделе «$trashTitle» — ничего не потеряется."
                } else {
                    "Tap a group to preview changes. Before merging, a snapshot of the original contacts is saved in $trashTitle so nothing is lost."
                }
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(
                    horizontal = PharosSpacing.screenHorizontal,
                    vertical = PharosSpacing.sm
                )
            ) {
                item(
                    key = "duplicates_safety_note",
                    contentType = CONTENT_TYPE_DUPLICATE_SAFETY_NOTE
                ) {
                    DuplicateSafetyNoteBanner(
                        message = listSafetyNote,
                        modifier = Modifier.padding(bottom = PharosSpacing.sm)
                    )
                }

                itemsIndexed(
                    items = clusters,
                    key = { index, cluster -> duplicateClusterItemKey(cluster, index) },
                    contentType = { _, _ -> CONTENT_TYPE_DUPLICATE_CLUSTER }
                ) { index, cluster ->
                    val isFirst = index == 0
                    val isLast = index == clusters.lastIndex
                    DuplicateGroupedItemSurface(isFirst = isFirst, isLast = isLast) {
                        DuplicateClusterRow(
                            cluster = cluster,
                            onClick = {
                                haptics.tick()
                                selectedCluster = cluster
                            }
                        )
                        if (!isLast) {
                            PharosInsetDivider(startIndent = ClusterDividerIndent)
                        }
                    }
                }
            }
        }
    }

    if (activeCluster != null && activeCluster.contacts.isNotEmpty()) {
        var mergeDispatched by remember(activeCluster) { mutableStateOf(false) }
        ModalBottomSheet(
            onDismissRequest = { selectedCluster = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DuplicateMergePreviewSheetContent(
                cluster = activeCluster,
                onConfirmMerge = { mergedContact ->
                    if (mergeDispatched) return@DuplicateMergePreviewSheetContent
                    mergeDispatched = true
                    haptics.confirm()
                    selectedCluster = null
                    onMergeCluster(activeCluster, mergedContact)
                },
                onDismiss = { selectedCluster = null }
            )
        }
    }
}

@Composable
private fun DuplicateSafetyNoteBanner(
    message: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ControlShape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(HintIconSize)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun DuplicateGroupedItemSurface(
    isFirst: Boolean,
    isLast: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PharosTheme.colors
    val isDark = colors.isDark
    val hairline = colors.hairline
    val itemShape = remember(isFirst, isLast) {
        when {
            isFirst && isLast -> FullCardShape
            isFirst -> TopCardShape
            isLast -> BottomCardShape
            else -> RectangleShape
        }
    }
    val borderModifier = if (isDark) {
        Modifier
    } else if (isFirst && isLast) {
        Modifier.border(HairlineWidth, hairline, itemShape)
    } else {
        Modifier
            .clipToBounds()
            .drawWithContent {
                drawContent()
                val strokePx = HairlineWidth.toPx()
                val halfStroke = strokePx / 2f
                val cornerPx = PharosCornerRadius.surface.toPx()
                when {
                    isFirst -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height + cornerPx),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    isLast -> drawRoundRect(
                        color = hairline,
                        topLeft = Offset(halfStroke, -cornerPx),
                        size = Size(size.width - strokePx, size.height + cornerPx - halfStroke),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = strokePx)
                    )
                    else -> {
                        drawLine(
                            color = hairline,
                            start = Offset(halfStroke, 0f),
                            end = Offset(halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                        drawLine(
                            color = hairline,
                            start = Offset(size.width - halfStroke, 0f),
                            end = Offset(size.width - halfStroke, size.height),
                            strokeWidth = strokePx
                        )
                    }
                }
            }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(borderModifier),
        shape = itemShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content
        )
    }
}

@Composable
private fun DuplicateClusterRow(
    cluster: DuplicateCluster,
    onClick: () -> Unit
) {
    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val namesLabel = remember(cluster.contacts, unnamedLabel) {
        buildClusterNamesLabel(cluster.contacts, unnamedLabel)
    }
    val reasonLabel = duplicateReasonLabel(cluster.reason)
    val formattedKey = remember(cluster.key, cluster.reason) {
        formatClusterKey(cluster)
    }
    val subtitle = remember(reasonLabel, formattedKey) {
        if (formattedKey != null) "$reasonLabel · $formattedKey" else reasonLabel
    }
    val recordsMeta = pluralStringResource(
        R.plurals.duplicates_records_meta,
        cluster.contacts.size,
        cluster.contacts.size
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.sm,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ClusterAvatarStack(
            contacts = cluster.contacts,
            unnamedFallback = unnamedLabel
        )

        Spacer(modifier = Modifier.width(ClusterSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = namesLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        Text(
            text = recordsMeta,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.width(PharosSpacing.xxs))

        Icon(
            imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(ChevronSize)
        )
    }
}

@Composable
private fun ClusterAvatarStack(
    contacts: List<ContactRecord>,
    unnamedFallback: String
) {
    val firstContact = contacts.firstOrNull()
    val secondContact = contacts.getOrNull(1)
    val firstName = firstContact?.displayName?.trim()?.ifBlank { unnamedFallback } ?: unnamedFallback
    val secondName = secondContact?.displayName?.trim()?.ifBlank { unnamedFallback }
    val firstPhoto = rememberContactPhotoBitmap(firstContact?.photoUri)
    val secondPhoto = rememberContactPhotoBitmap(secondContact?.photoUri)

    Box(modifier = Modifier.size(AvatarStackSize)) {
        if (secondName != null) {
            PharosAvatar(
                name = secondName,
                size = StackedAvatarSecondarySize,
                photo = secondPhoto,
                modifier = Modifier.align(Alignment.TopStart)
            )
            PharosAvatar(
                name = firstName,
                size = StackedAvatarPrimarySize,
                photo = firstPhoto,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .border(
                        width = StackedAvatarBorderWidth,
                        color = MaterialTheme.colorScheme.surface,
                        shape = CircleShape
                    )
            )
        } else {
            PharosAvatar(
                name = firstName,
                size = AvatarStackSize,
                photo = firstPhoto,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun DuplicateMergePreviewSheetContent(
    cluster: DuplicateCluster,
    onConfirmMerge: (ContactRecord) -> Unit,
    onDismiss: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    val isRussian = isRussianLocale()
    val unnamedLabel = stringResource(R.string.contacts_unnamed)
    val trashTitle = stringResource(R.string.trash_title)
    val undoActionLabel = stringResource(R.string.action_undo)
    val defaultMerged = remember(cluster) { DuplicateDetector.merge(cluster) }
    val nameOptions = remember(cluster, defaultMerged.displayName) {
        collectUniqueMergeNames(cluster.contacts, defaultMerged.displayName)
    }
    var selectedName by remember(cluster) {
        mutableStateOf(defaultMerged.displayName)
    }
    var isMerging by remember(cluster) {
        mutableStateOf(false)
    }
    val previewMerged = remember(cluster, selectedName) {
        DuplicateDetector.merge(
            cluster = cluster,
            canonicalName = selectedName.takeIf { it.isNotBlank() }
        )
    }
    val sourcePreviews = remember(cluster.contacts, unnamedLabel) {
        buildDuplicateSourcePreviews(cluster.contacts, unnamedLabel)
    }
    val mergeSummary = remember(cluster, previewMerged, unnamedLabel) {
        buildDuplicateMergeSummary(cluster, previewMerged, unnamedLabel)
    }
    val reasonLabel = duplicateReasonLabel(cluster.reason)
    val recordsMeta = pluralStringResource(
        R.plurals.duplicates_records_meta,
        cluster.contacts.size,
        cluster.contacts.size
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                bottom = PharosSpacing.md
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
            Text(
                text = stringResource(R.string.duplicates_preview_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$reasonLabel · $recordsMeta",
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (sourcePreviews.isNotEmpty()) {
            SourceContactsComparisonSection(
                contacts = cluster.contacts,
                previews = sourcePreviews,
                isRussian = isRussian
            )
        }

        if (nameOptions.size > 1) {
            CanonicalNameSelector(
                options = nameOptions,
                selectedName = selectedName,
                onSelect = { option ->
                    haptics.tick()
                    selectedName = option
                }
            )
        }

        MergedResultPreview(
            contact = previewMerged,
            summary = mergeSummary,
            isRussian = isRussian,
            unnamedFallback = unnamedLabel
        )

        MergeSnapshotReassuranceCard(
            headline = stringResource(R.string.duplicates_undo_hint),
            detail = if (isRussian) {
                "Снимок исходных карточек сохраняется в разделе «$trashTitle», а после объединения можно сразу нажать «$undoActionLabel» — ничего не потеряется."
            } else {
                "A snapshot of the original cards is saved in $trashTitle, and you can tap $undoActionLabel right away so nothing is lost."
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isMerging,
                shape = ControlShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = {
                    if (isMerging) return@Button
                    isMerging = true
                    onConfirmMerge(previewMerged)
                },
                enabled = !isMerging,
                shape = ControlShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.duplicates_merge_confirm),
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SourceContactsComparisonSection(
    contacts: List<ContactRecord>,
    previews: List<DuplicateSourcePreview>,
    isRussian: Boolean
) {
    val fontScale = LocalDensity.current.fontScale
    val sectionTitle = remember(previews.size, isRussian) {
        if (isRussian) {
            "Исходные записи (${previews.size})"
        } else {
            "Original records (${previews.size})"
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = sectionTitle,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val sideBySide = shouldUseSideBySideMergePreview(
                sourceCount = previews.size,
                availableWidthDp = maxWidth.value.toInt(),
                fontScale = fontScale
            )
            if (sideBySide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalAlignment = Alignment.Top
                ) {
                    previews.forEachIndexed { index, preview ->
                        SourceContactPreviewCard(
                            preview = preview,
                            photoUri = contacts.getOrNull(index)?.photoUri,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    previews.forEachIndexed { index, preview ->
                        SourceContactPreviewCard(
                            preview = preview,
                            photoUri = contacts.getOrNull(index)?.photoUri,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceContactPreviewCard(
    preview: DuplicateSourcePreview,
    photoUri: String?,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    val border = remember(colors.isDark, colors.hairline) {
        if (colors.isDark) null else BorderStroke(HairlineWidth, colors.hairline)
    }
    val photo = rememberContactPhotoBitmap(photoUri)

    Surface(
        modifier = modifier,
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                PharosAvatar(
                    name = preview.displayName,
                    size = SourceAvatarSize,
                    photo = photo
                )
                Text(
                    text = preview.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            if (preview.phones.isNotEmpty()) {
                SourcePreviewFieldBlock(
                    icon = Icons.Rounded.Call,
                    lines = preview.phones,
                    useTabularNumbers = true
                )
            }

            if (preview.emails.isNotEmpty()) {
                SourcePreviewFieldBlock(
                    icon = Icons.Rounded.Email,
                    lines = preview.emails
                )
            }

            if (preview.phones.isEmpty() && preview.emails.isEmpty()) {
                Text(
                    text = stringResource(R.string.hygiene_missing_contact_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SourcePreviewFieldBlock(
    icon: ImageVector,
    lines: List<String>,
    useTabularNumbers: Boolean = false
) {
    val valueStyle = if (useTabularNumbers) {
        PharosTextStyles.tabularNumberCaption
    } else {
        MaterialTheme.typography.bodySmall
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(SourceDetailIconSize)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            lines.forEach { line ->
                Text(
                    text = line,
                    style = valueStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MergeSnapshotReassuranceCard(
    headline: String,
    detail: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ControlShape,
        color = PharosTheme.colors.accentSoft,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(HintIconSize)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = PharosTheme.colors.accentInk
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = PharosTheme.colors.accentInk
                )
            }
        }
    }
}

@Composable
private fun CanonicalNameSelector(
    options: List<String>,
    selectedName: String,
    onSelect: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = stringResource(R.string.duplicates_choose_name),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        options.forEachIndexed { index, option ->
            val isSelected = option == selectedName
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelect(option) },
                        role = Role.RadioButton
                    )
                    .padding(vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = null
                )
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                Text(
                    text = option,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (index < options.lastIndex) {
                PharosInsetDivider(startIndent = 0.dp)
            }
        }
    }
}

@Composable
private fun MergedResultPreview(
    contact: ContactRecord,
    summary: DuplicateMergeSummary,
    isRussian: Boolean,
    unnamedFallback: String
) {
    val displayName = summary.keptName.ifBlank { unnamedFallback }
    val orgSubtitle = remember(contact.organization, contact.title) {
        buildOrgTitleSubtitle(contact.organization, contact.title)
    }
    val phones = summary.keptPhones
    val emails = summary.keptEmails
    val keepSummaryCaption = remember(summary, isRussian) {
        formatMergeKeepSummary(summary, isRussian)
    }
    val birthdayDisplay = remember(contact.birthday) {
        val raw = contact.birthday?.trim().orEmpty()
        if (raw.isEmpty()) null else DateTimeFormatters.formatBirthday(raw) ?: raw
    }
    val addresses = remember(contact.addresses) {
        contact.addresses
            .map { it.formatted.trim() }
            .filter(String::isNotBlank)
            .distinct()
    }
    val websites = remember(contact.websites) {
        contact.websites
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }
    val groupsAndTags = remember(contact.groups, contact.tags) {
        (contact.groups + contact.tags)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .sortedBy { it.lowercase(Locale.ROOT) }
    }
    val note = contact.note.trim()

    val hasDetails = phones.isNotEmpty() ||
        emails.isNotEmpty() ||
        birthdayDisplay != null ||
        addresses.isNotEmpty() ||
        websites.isNotEmpty() ||
        groupsAndTags.isNotEmpty() ||
        note.isNotEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.duplicates_preview_result),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = keepSummaryCaption,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = ControlShape,
            color = PharosTheme.colors.surfaceSubtle,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(PharosSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    val previewPhoto = rememberContactPhotoBitmap(contact.photoUri)
                    PharosAvatar(
                        name = displayName,
                        size = PreviewAvatarSize,
                        photo = previewPhoto,
                        isStarred = contact.favorite
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (orgSubtitle != null) {
                            Text(
                                text = orgSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (hasDetails) {
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline
                    )
                }

                if (phones.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Call,
                        label = stringResource(R.string.detail_section_phones),
                        lines = phones,
                        useTabularNumbers = true
                    )
                }
                if (emails.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Email,
                        label = stringResource(R.string.detail_section_emails),
                        lines = emails
                    )
                }
                if (birthdayDisplay != null) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Cake,
                        label = stringResource(R.string.detail_section_birthday),
                        lines = listOf(birthdayDisplay)
                    )
                }
                if (addresses.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.LocationOn,
                        label = stringResource(R.string.detail_section_addresses),
                        lines = addresses
                    )
                }
                if (websites.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Language,
                        label = stringResource(R.string.detail_section_websites),
                        lines = websites
                    )
                }
                if (groupsAndTags.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Group,
                        label = stringResource(R.string.detail_section_groups),
                        lines = listOf(groupsAndTags.joinToString(", "))
                    )
                }
                if (note.isNotEmpty()) {
                    PreviewDetailRow(
                        icon = Icons.Rounded.Description,
                        label = stringResource(R.string.detail_section_notes),
                        lines = listOf(note)
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewDetailRow(
    icon: ImageVector,
    label: String,
    lines: List<String>,
    useTabularNumbers: Boolean = false
) {
    val valueStyle = if (useTabularNumbers) {
        PharosTextStyles.tabularNumberBody
    } else {
        MaterialTheme.typography.bodyMedium
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(PreviewIconSize)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            lines.forEach { line ->
                Text(
                    text = line,
                    style = valueStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun duplicateReasonLabel(reason: DuplicateReason): String = when (reason) {
    DuplicateReason.EXACT_PHONE -> stringResource(R.string.duplicates_reason_exact_phone)
    DuplicateReason.PHONE_SUFFIX -> stringResource(R.string.duplicates_reason_phone_suffix)
    DuplicateReason.EXACT_EMAIL -> stringResource(R.string.duplicates_reason_exact_email)
    DuplicateReason.SIMILAR_NAME -> stringResource(R.string.duplicates_reason_similar_name)
}

@Composable
private fun isRussianLocale(): Boolean {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    return locale.language == "ru"
}

private fun formatMergeKeepSummary(
    summary: DuplicateMergeSummary,
    isRussian: Boolean
): String {
    val parts = buildList {
        add(if (isRussian) "имя" else "name")
        if (summary.keptPhones.isNotEmpty()) {
            add(
                if (isRussian) {
                    "тел.: ${summary.keptPhones.size}"
                } else {
                    val unit = if (summary.keptPhones.size == 1) "phone" else "phones"
                    "${summary.keptPhones.size} $unit"
                }
            )
        }
        if (summary.keptEmails.isNotEmpty()) {
            add(
                if (isRussian) {
                    "почта: ${summary.keptEmails.size}"
                } else {
                    val unit = if (summary.keptEmails.size == 1) "email" else "emails"
                    "${summary.keptEmails.size} $unit"
                }
            )
        }
        if (summary.preservedExtraFieldCount > 0) {
            add(
                if (isRussian) {
                    "доп. поля: ${summary.preservedExtraFieldCount}"
                } else {
                    "${summary.preservedExtraFieldCount} extra"
                }
            )
        }
    }
    val prefix = if (isRussian) "Сохранится:" else "Will keep:"
    return "$prefix ${parts.joinToString(" · ")}"
}

private fun collectFormattedPhones(contact: ContactRecord): List<String> =
    contact.effectivePhones()
        .map { PhoneNormalizer.format(it.number) }
        .filter(String::isNotBlank)
        .distinct()

private fun collectUniqueEmails(contact: ContactRecord): List<String> {
    val seen = LinkedHashMap<String, String>()
    contact.effectiveEmails().forEach { entry ->
        val trimmed = entry.address.trim()
        if (trimmed.isNotEmpty()) {
            seen.putIfAbsent(trimmed.lowercase(Locale.ROOT), trimmed)
        }
    }
    return seen.values.toList()
}

private fun countExtraFieldCategories(contact: ContactRecord): Int {
    var count = 0
    if (contact.organization.isNotBlank() || contact.title.isNotBlank()) count++
    if (!contact.birthday.isNullOrBlank()) count++
    if (contact.addresses.any { it.formatted.isNotBlank() }) count++
    if (contact.websites.any(String::isNotBlank)) count++
    if (contact.groups.any(String::isNotBlank) || contact.tags.any(String::isNotBlank)) count++
    if (contact.note.isNotBlank()) count++
    return count
}

private fun buildClusterNamesLabel(
    contacts: List<ContactRecord>,
    unnamedFallback: String
): String {
    val uniqueNames = contacts
        .map { it.displayName.trim() }
        .filter(String::isNotEmpty)
        .distinct()
    return if (uniqueNames.isEmpty()) unnamedFallback else uniqueNames.joinToString(", ")
}

private fun formatClusterKey(cluster: DuplicateCluster): String? {
    val raw = cluster.key.trim()
    if (raw.isEmpty() || raw in GENERIC_KEYS) return null
    val formatted = when (cluster.reason) {
        DuplicateReason.EXACT_PHONE -> PhoneNormalizer.format(raw)
        DuplicateReason.PHONE_SUFFIX -> {
            val suffix = raw.removePrefix(PREFIX_SUFFIX).trim()
            if (suffix.isEmpty()) "" else PhoneNormalizer.format(suffix)
        }
        DuplicateReason.EXACT_EMAIL -> raw.removePrefix(PREFIX_EMAIL).trim()
        DuplicateReason.SIMILAR_NAME -> raw.removePrefix(PREFIX_FUZZY).trim()
    }
    return formatted.takeIf(String::isNotBlank)
}

private fun buildOrgTitleSubtitle(organization: String, title: String): String? {
    val parts = listOf(title.trim(), organization.trim()).filter(String::isNotEmpty)
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}
