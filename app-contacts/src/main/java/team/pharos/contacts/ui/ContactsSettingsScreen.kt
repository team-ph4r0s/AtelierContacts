package team.pharos.contacts.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import team.pharos.common.ContactAccountInfo
import team.pharos.common.SupportLinks
import team.pharos.contacts.R
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosScreenProtectionRow
import team.pharos.design.components.PharosUpdatesSettingsSection
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp
private const val SUPPORT_DOMAIN_PREFIX = "app."
private const val SUPPORT_DOMAIN_FALLBACK = "lava.top"

@Suppress("UNUSED_PARAMETER")
@Composable
fun ContactsSettingsScreen(
    editionLabel: String,
    versionName: String,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean = true,
    onScreenProtectionChange: (Boolean) -> Unit = {},
    sortByLastName: Boolean,
    onToggleSortByLastName: () -> Unit,
    accounts: List<ContactAccountInfo>,
    selectedAccountKey: String?,
    onSelectAccountFilter: (String?) -> Unit,
    onOpenSimImport: () -> Unit = {},
    onOpenBackupSync: () -> Unit = {},
    onOpenAuditLog: () -> Unit = {},
    onOpenSupportUrl: () -> Unit,
    onOpenAbout: () -> Unit,
    showSupportBanner: Boolean,
    onSupportBannerLater: () -> Unit,
    onSupportBannerDismissForever: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTransferHub: () -> Unit = {},
    onOpenHelpGuide: () -> Unit = {},
    isOfflineEdition: Boolean = false,
    updateIntervalDays: Int = 7,
    updateLastCheckedMillis: Long = 0L,
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onUpdateIntervalChange: (Int) -> Unit = {},
    onCheckUpdateNow: () -> Unit = {},
    onOpenReleasesPage: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = PharosSpacing.screenHorizontal,
                vertical = PharosSpacing.md
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
    ) {
        AppearanceSection(
            themeMode = themeMode,
            onThemeModeChange = { mode ->
                haptics.tick()
                onThemeModeChange(mode)
            },
            dynamicColor = dynamicColor,
            onDynamicColorChange = { enabled ->
                haptics.tick()
                onDynamicColorChange(enabled)
            },
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = { enabled ->
                haptics.tick()
                onHapticsEnabledChange(enabled)
            }
        )

        ContactsSection(
            sortByLastName = sortByLastName,
            onToggleSortByLastName = onToggleSortByLastName,
            accounts = accounts,
            selectedAccountKey = selectedAccountKey,
            onSelectAccountFilter = { key ->
                haptics.tick()
                onSelectAccountFilter(key)
            }
        )

        DataAndPrivacySection(
            screenProtectionEnabled = screenProtectionEnabled,
            onScreenProtectionChange = onScreenProtectionChange,
            onOpenTransferHub = {
                haptics.tick()
                onOpenTransferHub()
            },
            onOpenAuditLog = {
                haptics.tick()
                onOpenAuditLog()
            }
        )

        PharosUpdatesSettingsSection(
            isOfflineEdition = isOfflineEdition,
            intervalDays = updateIntervalDays,
            lastCheckedMillis = updateLastCheckedMillis,
            isChecking = isCheckingUpdate,
            statusMessage = updateStatusMessage,
            onIntervalChange = onUpdateIntervalChange,
            onCheckNow = onCheckUpdateNow,
            onOpenReleasesPage = onOpenReleasesPage
        )

        ProjectAndSupportSection(
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenHelpGuide = {
                haptics.tick()
                onOpenHelpGuide()
            },
            onOpenSupportUrl = {
                haptics.tick()
                onOpenSupportUrl()
            },
            onOpenAbout = {
                haptics.tick()
                onOpenAbout()
            }
        )
    }
}

@Composable
private fun AppearanceSection(
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.settings_appearance)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.settings_theme_mode),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            ThemeModeSegmentedSelector(
                selected = themeMode,
                onSelect = onThemeModeChange
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.settings_dynamic_color),
                subtitleMaxLines = 6,
                trailing = {
                    Switch(
                        checked = dynamicColor,
                        onCheckedChange = onDynamicColorChange
                    )
                },
                onClick = { onDynamicColorChange(!dynamicColor) }
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_haptics),
            subtitleMaxLines = 6,
            trailing = {
                Switch(
                    checked = hapticsEnabled,
                    onCheckedChange = onHapticsEnabledChange
                )
            },
            onClick = { onHapticsEnabledChange(!hapticsEnabled) }
        )
    }
}

@Composable
private fun ContactsSection(
    sortByLastName: Boolean,
    onToggleSortByLastName: () -> Unit,
    accounts: List<ContactAccountInfo>,
    selectedAccountKey: String?,
    onSelectAccountFilter: (String?) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.settings_contacts_section)) {
        PharosListRow(
            title = stringResource(R.string.action_sort_last_name),
            subtitleMaxLines = 6,
            trailing = {
                Switch(
                    checked = sortByLastName,
                    onCheckedChange = { checked ->
                        if (checked != sortByLastName) {
                            onToggleSortByLastName()
                        }
                    }
                )
            },
            onClick = onToggleSortByLastName
        )

        if (accounts.size > 1) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            AccountVisibilityRow(
                accounts = accounts,
                selectedAccountKey = selectedAccountKey,
                onSelectAccountFilter = onSelectAccountFilter
            )
        }
    }
}

@Composable
private fun AccountVisibilityRow(
    accounts: List<ContactAccountInfo>,
    selectedAccountKey: String?,
    onSelectAccountFilter: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedAccount = remember(accounts, selectedAccountKey) {
        if (selectedAccountKey == null) {
            null
        } else {
            accounts.firstOrNull { ContactsSearchFilter.accountKey(it) == selectedAccountKey }
        }
    }
    val allLabel = stringResource(R.string.filter_all)

    Box(modifier = Modifier.fillMaxWidth()) {
        PharosListRow(
            title = stringResource(R.string.settings_account_filter),
            subtitle = selectedAccount?.displayLabel() ?: allLabel,
            subtitleMaxLines = 6,
            trailing = {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(TrailingIconSize)
                )
            },
            onClick = { expanded = true }
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            AccountMenuOption(
                label = allLabel,
                count = null,
                isSelected = selectedAccountKey == null,
                onClick = {
                    expanded = false
                    onSelectAccountFilter(null)
                }
            )
            accounts.forEach { account ->
                val key = ContactsSearchFilter.accountKey(account)
                AccountMenuOption(
                    label = account.displayLabel(),
                    count = account.contactCount,
                    isSelected = key == selectedAccountKey,
                    onClick = {
                        expanded = false
                        onSelectAccountFilter(key)
                    }
                )
            }
        }
    }
}

@Composable
private fun AccountMenuOption(
    label: String,
    count: Int?,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (count != null) {
                    Text(
                        text = count.toString(),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        },
        trailingIcon = if (isSelected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ExternalIconSize)
                )
            }
        } else {
            null
        },
        onClick = onClick
    )
}

@Composable
private fun DataAndPrivacySection(
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    onOpenTransferHub: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.settings_data_privacy_section)) {
        PharosListRow(
            title = stringResource(R.string.settings_transfer_hub),
            subtitle = stringResource(R.string.settings_transfer_hub_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenTransferHub
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.vault_audit_log_title),
            subtitle = stringResource(R.string.vault_audit_log_subtitle),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAuditLog
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosScreenProtectionRow(
            enabled = screenProtectionEnabled,
            onCheckedChange = onScreenProtectionChange
        )
    }
}

@Composable
private fun ProjectAndSupportSection(
    editionLabel: String,
    versionName: String,
    onOpenHelpGuide: () -> Unit,
    onOpenSupportUrl: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val supportHost = remember {
        SupportLinks.DONATION_URL
            .toUri()
            .host
            ?.removePrefix(SUPPORT_DOMAIN_PREFIX)
            ?.takeIf(String::isNotBlank)
            ?: SUPPORT_DOMAIN_FALLBACK
    }

    val fullStandardLabel = stringResource(R.string.edition_standard)
    val fullOfflineLabel = stringResource(R.string.edition_offline)
    val shortEditionLabel = when (editionLabel) {
        fullStandardLabel -> stringResource(R.string.edition_standard_short)
        fullOfflineLabel -> stringResource(R.string.edition_offline_short)
        else -> editionLabel
    }

    PharosGroupedSection(title = stringResource(R.string.settings_project_support_section)) {
        PharosListRow(
            title = stringResource(R.string.settings_help_guide),
            subtitle = stringResource(R.string.settings_help_guide_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenHelpGuide
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_support_link),
            subtitle = stringResource(R.string.settings_support_desc),
            subtitleMaxLines = 6,
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ExternalIconSize)
                )
            },
            onClick = onOpenSupportUrl
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_about_license),
            subtitle = stringResource(R.string.settings_about_license_desc),
            subtitleMaxLines = 6,
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.settings_edition_row),
            subtitleMaxLines = 6,
            meta = "$versionName · $shortEditionLabel"
        )
    }
}

@Composable
private fun ThemeModeSegmentedSelector(
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val systemLabel = stringResource(R.string.settings_theme_system)
    val lightLabel = stringResource(R.string.settings_theme_light)
    val darkLabel = stringResource(R.string.settings_theme_dark)
    val amoledLabel = stringResource(R.string.settings_theme_amoled)
    val options = remember(systemLabel, lightLabel, darkLabel, amoledLabel) {
        listOf(
            PharosThemeMode.SYSTEM to systemLabel,
            PharosThemeMode.LIGHT to lightLabel,
            PharosThemeMode.DARK to darkLabel,
            PharosThemeMode.AMOLED to amoledLabel
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(SegmentedTrackPadding),
        horizontalArrangement = Arrangement.spacedBy(SegmentedItemSpacing)
    ) {
        options.forEach { (mode, label) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(
                        if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) }
                    )
                    .padding(
                        horizontal = PharosSpacing.xxs,
                        vertical = SegmentedItemVerticalPadding
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}

private fun ContactAccountInfo.displayLabel(): String =
    name.ifBlank { type }
