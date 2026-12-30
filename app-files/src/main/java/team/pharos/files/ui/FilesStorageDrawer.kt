package team.pharos.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.vault.RegisteredVaultInfo

private val DrawerMaxWidth = 320.dp
private val DrawerIconSize = 22.dp
private val DrawerTrailingIconSize = 18.dp
private val DrawerHairlineThickness = 0.5.dp
private val DrawerCapacityBarHeight = 3.dp
private val DrawerStatusDotSize = 8.dp
private const val DRAWER_CAPACITY_WARNING_THRESHOLD = 0.9f
private const val DRAWER_BAR_INACTIVE_ALPHA = 0.55f
private const val NETWORK_PROTOCOLS_SUBTITLE = "SFTP / FTPS / FTP / WebDAV"

@Composable
private fun rememberDrawerLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
}

private fun drawerText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en

@Composable
fun FilesStorageDrawerContent(
    storageRoots: List<StorageRoot>,
    activeRootId: String,
    storageAccessStatus: StorageAccessStatus,
    safRoots: List<SafRootBookmark>,
    onSelectRoot: (StorageRoot) -> Unit,
    onOpenRecents: () -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenNetwork: () -> Unit,
    onOpenSafRoot: (SafRootBookmark) -> Unit,
    onAddSafFolder: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    modifier: Modifier = Modifier,
    registeredVaults: List<RegisteredVaultInfo> = emptyList(),
    unlockedVaultIds: Set<String> = emptySet(),
    activeVaultId: String? = null,
    onSelectRegisteredVault: (RegisteredVaultInfo) -> Unit = { onOpenVault() },
    isRecentsSelected: Boolean = false,
    isTrashSelected: Boolean = false,
    isVaultSelected: Boolean = false,
    isNetworkSelected: Boolean = false,
    isNetworkSupported: Boolean = true,
    onCloseDrawer: (() -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val locale = rememberDrawerLocale()
    val isRu = locale.language.equals("ru", ignoreCase = true)
    val isAnyPlaceSelected = isRecentsSelected || isTrashSelected || isVaultSelected || isNetworkSelected

    ModalDrawerSheet(
        modifier = modifier.widthIn(max = DrawerMaxWidth),
        drawerContainerColor = MaterialTheme.colorScheme.surface,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        drawerTonalElevation = 0.dp,
        windowInsets = DrawerDefaults.windowInsets
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = PharosSpacing.lg)
        ) {
            DrawerHeader(
                title = stringResource(R.string.files_nav_browse),
                onCloseDrawer = onCloseDrawer?.let { close ->
                    {
                        haptics.tick()
                        close()
                    }
                }
            )

            HorizontalDivider(
                thickness = DrawerHairlineThickness,
                color = PharosTheme.colors.hairline
            )

            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            DrawerSectionHeader(title = drawerText(isRu, "Устройство", "Device"))

            storageRoots.forEach { root ->
                val isSelected = !isAnyPlaceSelected && root.id == activeRootId
                val title = root.label.ifBlank { fallbackLabelForStorageRoot(root.type) }
                val showCapacity = root.type != StorageRootType.SANDBOX && root.totalBytes > 0L
                val subtitle = when {
                    root.type == StorageRootType.SANDBOX -> drawerText(
                        isRu,
                        "Внутренняя папка приложения",
                        "Private app folder"
                    )
                    showCapacity -> stringResource(
                        R.string.files_storage_space_summary,
                        SafFileHelper.formatFileSize(root.freeBytes, locale),
                        SafFileHelper.formatFileSize(root.totalBytes, locale)
                    )
                    else -> null
                }

                DrawerDestinationRow(
                    icon = iconForStorageRoot(root.type),
                    title = title,
                    subtitle = subtitle,
                    selected = isSelected,
                    useTabularSubtitle = showCapacity,
                    capacityFraction = if (showCapacity) root.usedFraction else null,
                    onClick = {
                        haptics.tick()
                        onSelectRoot(root)
                    }
                )
            }

            if (storageAccessStatus == StorageAccessStatus.SAF_OR_SANDBOX_ONLY) {
                DrawerActionRow(
                    icon = Icons.Rounded.LockOpen,
                    title = stringResource(R.string.files_all_access_settings_title),
                    subtitle = stringResource(R.string.files_all_access_settings_desc),
                    iconTint = PharosTheme.colors.accentInk,
                    titleColor = PharosTheme.colors.accentInk,
                    subtitleMaxLines = 4,
                    showTrailingChevron = true,
                    onClick = {
                        haptics.tick()
                        onRequestAllFilesAccess()
                    }
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            DrawerSectionHeader(title = stringResource(R.string.files_dirvault_drawer_section))

            if (registeredVaults.isEmpty()) {
                DrawerDestinationRow(
                    icon = Icons.Rounded.EnhancedEncryption,
                    title = stringResource(R.string.files_nav_vault),
                    subtitle = drawerText(
                        isRu,
                        "Создать или открыть сейф",
                        "Create or open a vault"
                    ),
                    selected = isVaultSelected,
                    onClick = {
                        haptics.tick()
                        onOpenVault()
                    }
                )
            } else {
                registeredVaults.forEach { vault ->
                    val isUnlocked = vault.vaultId in unlockedVaultIds
                    val isThisVaultSelected = isVaultSelected && activeVaultId == vault.vaultId
                    DrawerDestinationRow(
                        icon = if (isUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        title = vault.displayName,
                        subtitle = if (isUnlocked) {
                            stringResource(R.string.files_dirvault_state_unlocked)
                        } else {
                            stringResource(R.string.files_dirvault_state_locked)
                        },
                        selected = isThisVaultSelected,
                        showActiveIndicator = isUnlocked,
                        onClick = {
                            haptics.tick()
                            onSelectRegisteredVault(vault)
                        }
                    )
                }
                DrawerActionRow(
                    icon = Icons.Rounded.EnhancedEncryption,
                    title = stringResource(R.string.files_nav_vault),
                    iconTint = if (isVaultSelected && activeVaultId == null) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    titleColor = if (isVaultSelected && activeVaultId == null) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    emphasizeTitle = isVaultSelected && activeVaultId == null,
                    showTrailingChevron = true,
                    onClick = {
                        haptics.tick()
                        onOpenVault()
                    }
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            DrawerSectionHeader(title = stringResource(R.string.files_drawer_places_section))

            DrawerDestinationRow(
                icon = Icons.Rounded.Schedule,
                title = stringResource(R.string.files_recents_title),
                selected = isRecentsSelected,
                onClick = {
                    haptics.tick()
                    onOpenRecents()
                }
            )

            DrawerDestinationRow(
                icon = Icons.Outlined.DeleteOutline,
                title = stringResource(R.string.files_trash_title),
                selected = isTrashSelected,
                onClick = {
                    haptics.tick()
                    onOpenTrash()
                }
            )

            if (isNetworkSupported) {
                DrawerDestinationRow(
                    icon = Icons.Rounded.Cloud,
                    title = stringResource(R.string.files_nav_network),
                    subtitle = NETWORK_PROTOCOLS_SUBTITLE,
                    selected = isNetworkSelected,
                    onClick = {
                        haptics.tick()
                        onOpenNetwork()
                    }
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            DrawerSectionHeader(
                title = stringResource(R.string.files_settings_saf_folders)
            )

            safRoots.forEach { bookmark ->
                val folderTitle = bookmark.displayName.ifBlank {
                    drawerText(isRu, "Внешняя папка", "External folder")
                }
                DrawerActionRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = folderTitle,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    titleColor = MaterialTheme.colorScheme.onSurface,
                    showTrailingChevron = true,
                    onClick = {
                        haptics.tick()
                        onOpenSafRoot(bookmark)
                    }
                )
            }

            DrawerActionRow(
                icon = Icons.Rounded.Add,
                title = drawerText(isRu, "Подключить папку", "Connect folder"),
                iconTint = PharosTheme.colors.accentInk,
                titleColor = PharosTheme.colors.accentInk,
                emphasizeTitle = true,
                showTrailingChevron = false,
                onClick = {
                    haptics.tick()
                    onAddSafFolder()
                }
            )
        }
    }
}

@Composable
private fun DrawerHeader(
    title: String,
    onCloseDrawer: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = if (onCloseDrawer != null) PharosSpacing.xxs else PharosSpacing.md,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onCloseDrawer != null) {
            IconButton(
                onClick = onCloseDrawer,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.files_drawer_close_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DrawerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xxs
            )
            .semantics { heading() }
    )
}

@Composable
private fun DrawerDestinationRow(
    icon: ImageVector,
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    useTabularSubtitle: Boolean = false,
    capacityFraction: Float? = null,
    showActiveIndicator: Boolean = false
) {
    val containerColor = if (selected) PharosTheme.colors.accentSoft else Color.Transparent
    val iconTint = when {
        selected -> PharosTheme.colors.accentInk
        showActiveIndicator -> PharosTheme.colors.accentInk
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val titleColor = if (selected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface
    val subtitleColor = when {
        selected -> PharosTheme.colors.accentInk.copy(alpha = 0.85f)
        showActiveIndicator -> PharosTheme.colors.accentInk
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(containerColor)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            )
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.sm, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(DrawerIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = if (useTabularSubtitle) {
                        PharosTextStyles.tabularNumberCaption
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    color = subtitleColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (capacityFraction != null) {
                Spacer(modifier = Modifier.height(2.dp))
                DrawerCapacityBar(
                    usedFraction = capacityFraction,
                    selected = selected
                )
            }
        }
        if (showActiveIndicator) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Box(
                modifier = Modifier
                    .size(DrawerStatusDotSize)
                    .clip(CircleShape)
                    .background(PharosTheme.colors.accentInk)
            )
        }
    }
}

@Composable
private fun DrawerActionRow(
    icon: ImageVector,
    title: String,
    iconTint: Color,
    titleColor: Color,
    onClick: () -> Unit,
    subtitle: String? = null,
    subtitleMaxLines: Int = 3,
    emphasizeTitle: Boolean = false,
    showTrailingChevron: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.sm, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(DrawerIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = if (emphasizeTitle) FontWeight.Medium else FontWeight.Normal
                ),
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (showTrailingChevron) {
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(DrawerTrailingIconSize)
            )
        }
    }
}

@Composable
private fun DrawerCapacityBar(
    usedFraction: Float,
    selected: Boolean
) {
    val clamped = usedFraction.coerceIn(0f, 1f)
    val fillColor = when {
        clamped >= DRAWER_CAPACITY_WARNING_THRESHOLD -> PharosTheme.colors.warning
        selected -> PharosTheme.colors.accentInk
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DRAWER_BAR_INACTIVE_ALPHA)
    }
    val trackColor = if (selected) {
        PharosTheme.colors.accentInk.copy(alpha = 0.16f)
    } else {
        PharosTheme.colors.surfaceSubtle
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(DrawerCapacityBarHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped)
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .background(fillColor)
            )
        }
    }
}

private fun iconForStorageRoot(type: StorageRootType): ImageVector = when (type) {
    StorageRootType.INTERNAL -> Icons.Rounded.PhoneAndroid
    StorageRootType.SD_CARD -> Icons.Rounded.SdCard
    StorageRootType.OTG -> Icons.Rounded.Usb
    StorageRootType.SANDBOX -> Icons.Rounded.Folder
    StorageRootType.SAF -> Icons.Outlined.FolderOpen
    StorageRootType.VAULT -> Icons.Rounded.Lock
    StorageRootType.REMOTE -> Icons.Rounded.Cloud
}

@Composable
private fun fallbackLabelForStorageRoot(type: StorageRootType): String = when (type) {
    StorageRootType.INTERNAL -> stringResource(R.string.files_storage_internal)
    StorageRootType.SD_CARD -> stringResource(R.string.files_storage_sd_card)
    StorageRootType.OTG -> stringResource(R.string.files_storage_otg)
    StorageRootType.SANDBOX -> stringResource(R.string.files_storage_sandbox)
    StorageRootType.SAF -> stringResource(R.string.files_settings_saf_folders)
    StorageRootType.VAULT -> stringResource(R.string.files_nav_vault)
    StorageRootType.REMOTE -> stringResource(R.string.files_nav_network)
}
