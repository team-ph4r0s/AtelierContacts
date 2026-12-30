package team.pharos.files.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.FileEntry

private val HairlineWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val IconPlateSize = 40.dp
private val GridIconPlateSize = 44.dp
private val FileIconSize = 20.dp
private const val HIDDEN_ITEM_ALPHA = 0.68f

internal enum class BrowserViewMode { WAITING, EMPTY, GRID, LIST }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileListRow(
    entry: FileEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    locale: Locale,
    dateFormatters: FileDateFormatters,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val visual = resolveEntryVisual(entry)
    val metaText = formatEntrySubtitle(entry, locale, dateFormatters)
    val rowBg = if (isSelected) PharosTheme.colors.accentSoft.copy(alpha = 0.55f) else Color.Transparent
    val contentAlpha = if (entry.isHidden && !isSelected) HIDDEN_ITEM_ALPHA else 1f
    val moreCd = stringResource(R.string.files_action_more_cd, entry.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .semantics { selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .alpha(contentAlpha)
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .background(visual.plateColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = null,
                tint = visual.tint,
                modifier = Modifier.size(FileIconSize)
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(contentAlpha),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = metaText,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isSelectionMode) {
            Box(
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = moreCd,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileGridCard(
    entry: FileEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    locale: Locale,
    dateFormatters: FileDateFormatters,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = resolveEntryVisual(entry)
    val sizeOrCount = formatEntryPrimaryMeta(entry, locale)
    val dateLabel = remember(entry.lastModifiedMillis, dateFormatters) {
        formatCompactDate(entry.lastModifiedMillis, dateFormatters)
    }
    val metaLine = remember(sizeOrCount, dateLabel) { "$sizeOrCount · $dateLabel" }
    val contentAlpha = if (entry.isHidden && !isSelected) HIDDEN_ITEM_ALPHA else 1f
    val border = when {
        isSelected -> BorderStroke(SelectedBorderWidth, MaterialTheme.colorScheme.primary)
        !PharosTheme.colors.isDark -> BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
        else -> null
    }
    val containerColor = if (isSelected) {
        PharosTheme.colors.accentSoft.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val moreCd = stringResource(R.string.files_action_more_cd, entry.name)

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .semantics { selected = isSelected }
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.sm, end = PharosSpacing.xxs, top = PharosSpacing.sm, bottom = PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(GridIconPlateSize)
                        .alpha(contentAlpha)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(visual.plateColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.tint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (isSelectionMode) {
                    Box(
                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(PharosSpacing.minTouchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onMoreClick)
                            .semantics { contentDescription = moreCd },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(end = PharosSpacing.xs)
                    .alpha(contentAlpha)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = metaLine,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(end = PharosSpacing.xs)
                    .alpha(contentAlpha)
            )
        }
    }
}
