package team.pharos.notes.ui

import android.content.Context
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.concurrent.atomic.AtomicBoolean
import team.pharos.common.SupportLinks
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosSupportBanner
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R

private val TrailingIconSize = 20.dp
private val ExternalIconSize = 18.dp
private val SegmentedTrackPadding = 3.dp
private val SegmentedItemSpacing = 2.dp
private val SegmentedItemVerticalPadding = 6.dp

private const val SUPPORT_DOMAIN_FALLBACK = "app.lava.top"
private const val SUPPORT_PREFS_NAME = "pharos_notes_support_prefs"
private const val KEY_SUPPORT_FIRST_LAUNCH_MS = "first_launch_ms"
private const val KEY_SUPPORT_LAUNCH_COUNT = "launch_count"
private const val KEY_SUPPORT_DISMISSED_FOREVER = "dismissed_forever"
private const val KEY_SUPPORT_LATER_UNTIL_MS = "later_until_ms"
private const val SUPPORT_MIN_LAUNCHES = 5
private const val SUPPORT_COOLDOWN_MS = 30L * 24L * 60L * 60L * 1000L

private object NotesSupportBannerGate {
    private val sessionLaunchRecorded = AtomicBoolean(false)

    fun evaluateAndRecordSession(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        val storedFirstLaunch = prefs.getLong(KEY_SUPPORT_FIRST_LAUNCH_MS, 0L)
        val firstLaunch = if (storedFirstLaunch > 0L) storedFirstLaunch else nowMs
        val currentLaunches = prefs.getInt(KEY_SUPPORT_LAUNCH_COUNT, 0)
        val launchCount = if (sessionLaunchRecorded.compareAndSet(false, true)) {
            val incremented = currentLaunches + 1
            prefs.edit {
                if (storedFirstLaunch <= 0L) {
                    putLong(KEY_SUPPORT_FIRST_LAUNCH_MS, firstLaunch)
                }
                putInt(KEY_SUPPORT_LAUNCH_COUNT, incremented)
            }
            incremented
        } else {
            if (storedFirstLaunch <= 0L) {
                prefs.edit { putLong(KEY_SUPPORT_FIRST_LAUNCH_MS, firstLaunch) }
            }
            currentLaunches
        }
        val dismissedForever = prefs.getBoolean(KEY_SUPPORT_DISMISSED_FOREVER, false)
        val laterUntil = prefs.getLong(KEY_SUPPORT_LATER_UNTIL_MS, 0L)
        val elapsed = (nowMs - firstLaunch).coerceAtLeast(0L)
        return !dismissedForever &&
            launchCount >= SUPPORT_MIN_LAUNCHES &&
            elapsed >= SUPPORT_COOLDOWN_MS &&
            nowMs >= laterUntil
    }

    fun deferPrompt(context: Context, nowMs: Long = System.currentTimeMillis()) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putLong(KEY_SUPPORT_LATER_UNTIL_MS, nowMs + SUPPORT_COOLDOWN_MS) }
    }

    fun dismissForever(context: Context) {
        val prefs = (context.applicationContext ?: context)
            .getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putBoolean(KEY_SUPPORT_DISMISSED_FOREVER, true) }
    }
}

@Composable
fun NotesSettingsScreen(
    editionLabel: String,
    versionName: String,
    isOfflineFlavor: Boolean,
    notesCount: Int,
    archivedCount: Int,
    trashedCount: Int,
    lockedCount: Int,
    useMasonryGrid: Boolean,
    onUseMasonryGridChange: (Boolean) -> Unit,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenGraph: () -> Unit,
    onExportAllZip: () -> Unit,
    onEmptyTrash: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenVaultBackup: () -> Unit,
    onOpenAuditLog: () -> Unit,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val safeTrashedCount = trashedCount.coerceAtLeast(0)
    var showSupportBanner by remember(context) {
        mutableStateOf(NotesSupportBannerGate.evaluateAndRecordSession(context))
    }
    var showEmptyTrashConfirm by rememberSaveable { mutableStateOf(false) }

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
            onThemeModeChange = onThemeModeChange,
            dynamicColor = dynamicColor,
            onDynamicColorChange = onDynamicColorChange,
            hapticsEnabled = hapticsEnabled,
            onHapticsEnabledChange = onHapticsEnabledChange,
            useMasonryGrid = useMasonryGrid,
            onUseMasonryGridChange = onUseMasonryGridChange
        )

        NotesAndExportSection(
            notesCount = notesCount,
            archivedCount = archivedCount,
            trashedCount = safeTrashedCount,
            lockedCount = lockedCount,
            onOpenGraph = onOpenGraph,
            onExportAllZip = onExportAllZip,
            onRequestEmptyTrash = { showEmptyTrashConfirm = true }
        )

        PrivacyAndBackupSection(
            isOfflineFlavor = isOfflineFlavor,
            onOpenVaultBackup = onOpenVaultBackup,
            onOpenCloudSync = onOpenCloudSync,
            onOpenAuditLog = onOpenAuditLog
        )

        if (showSupportBanner) {
            PharosSupportBanner(
                title = stringResource(R.string.notes_settings_support_banner_title),
                body = stringResource(R.string.notes_settings_support_banner_body),
                ctaLabel = stringResource(R.string.notes_settings_support_banner_cta),
                dismissLabel = stringResource(R.string.notes_settings_support_banner_dismiss_forever),
                laterLabel = stringResource(R.string.notes_settings_support_banner_later),
                onSupport = onOpenDonation,
                onDismissForever = {
                    NotesSupportBannerGate.dismissForever(context)
                    showSupportBanner = false
                },
                onLater = {
                    NotesSupportBannerGate.deferPrompt(context)
                    showSupportBanner = false
                }
            )
        }

        SupportAndAboutSection(
            editionLabel = editionLabel,
            versionName = versionName,
            onOpenDonation = onOpenDonation,
            onOpenAbout = onOpenAbout
        )
    }

    if (showEmptyTrashConfirm && safeTrashedCount > 0) {
        EmptyTrashConfirmDialog(
            onConfirm = {
                showEmptyTrashConfirm = false
                onEmptyTrash()
            },
            onDismiss = { showEmptyTrashConfirm = false }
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
    onHapticsEnabledChange: (Boolean) -> Unit,
    useMasonryGrid: Boolean,
    onUseMasonryGridChange: (Boolean) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.notes_settings_section_appearance)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.notes_settings_theme_label),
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
            SettingsToggleRow(
                title = stringResource(R.string.notes_settings_dynamic_color),
                checked = dynamicColor,
                onCheckedChange = onDynamicColorChange
            )
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.notes_settings_haptics),
            checked = hapticsEnabled,
            onCheckedChange = onHapticsEnabledChange
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)
        SettingsToggleRow(
            title = stringResource(R.string.notes_settings_masonry_grid),
            subtitle = stringResource(R.string.notes_settings_masonry_grid_desc),
            checked = useMasonryGrid,
            onCheckedChange = onUseMasonryGridChange
        )
    }
}

@Composable
private fun NotesAndExportSection(
    notesCount: Int,
    archivedCount: Int,
    trashedCount: Int,
    lockedCount: Int,
    onOpenGraph: () -> Unit,
    onExportAllZip: () -> Unit,
    onRequestEmptyTrash: () -> Unit
) {
    val safeNotesCount = notesCount.coerceAtLeast(0)
    val safeArchivedCount = archivedCount.coerceAtLeast(0)
    val safeLockedCount = lockedCount.coerceAtLeast(0)
    val notesLabel = pluralStringResource(R.plurals.notes_count, safeNotesCount, safeNotesCount)

    PharosGroupedSection(title = stringResource(R.string.notes_settings_section_notes_export)) {
        PharosListRow(
            title = stringResource(R.string.notes_settings_graph),
            subtitle = stringResource(R.string.notes_settings_graph_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenGraph
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_export_zip),
            subtitle = stringResource(R.string.notes_settings_export_zip_desc, notesLabel),
            trailing = { RowChevronIcon() },
            onClick = onExportAllZip
        )
        if (safeArchivedCount > 0 || safeLockedCount > 0) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.notes_settings_library_summary),
                subtitle = stringResource(
                    R.string.notes_settings_library_counts,
                    safeArchivedCount,
                    safeLockedCount
                )
            )
        }
        if (trashedCount > 0) {
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.notes_settings_empty_trash),
                subtitle = stringResource(R.string.notes_settings_empty_trash_desc),
                meta = pluralStringResource(R.plurals.notes_count, trashedCount, trashedCount),
                trailing = {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = PharosTheme.colors.danger,
                        modifier = Modifier.size(TrailingIconSize)
                    )
                },
                onClick = onRequestEmptyTrash
            )
        }
    }
}

@Composable
private fun PrivacyAndBackupSection(
    isOfflineFlavor: Boolean,
    onOpenVaultBackup: () -> Unit,
    onOpenCloudSync: () -> Unit,
    onOpenAuditLog: () -> Unit
) {
    val cloudSyncSubtitle = if (isOfflineFlavor) {
        stringResource(R.string.notes_settings_cloud_sync_offline_desc)
    } else {
        stringResource(R.string.notes_settings_cloud_sync_desc)
    }

    PharosGroupedSection(title = stringResource(R.string.notes_settings_section_privacy)) {
        PharosListRow(
            title = stringResource(R.string.notes_settings_vault_backup),
            subtitle = stringResource(R.string.notes_settings_vault_backup_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenVaultBackup
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_cloud_sync),
            subtitle = cloudSyncSubtitle,
            trailing = { RowChevronIcon() },
            onClick = onOpenCloudSync
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_audit_log),
            subtitle = stringResource(R.string.notes_settings_audit_log_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenAuditLog
        )
    }
}

@Composable
private fun SupportAndAboutSection(
    editionLabel: String,
    versionName: String,
    onOpenDonation: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val supportHost = remember {
        SupportLinks.DONATION_URL
            .toUri()
            .host
            ?.takeIf(String::isNotBlank)
            ?: SUPPORT_DOMAIN_FALLBACK
    }

    PharosGroupedSection(title = stringResource(R.string.notes_settings_section_support)) {
        PharosListRow(
            title = stringResource(R.string.notes_settings_support),
            subtitle = stringResource(R.string.notes_settings_support_desc),
            meta = supportHost,
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(ExternalIconSize)
                )
            },
            onClick = onOpenDonation
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_about),
            subtitle = stringResource(R.string.notes_settings_about_license_desc),
            trailing = { RowChevronIcon() },
            onClick = onOpenAbout
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_edition),
            meta = editionLabel
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.notes_settings_version),
            meta = versionName
        )
    }
}

@Composable
private fun EmptyTrashConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = stringResource(R.string.notes_settings_empty_trash_confirm_title))
        },
        text = {
            Text(text = stringResource(R.string.notes_settings_empty_trash_confirm_body))
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.notes_settings_empty_trash_confirm_action),
                    color = PharosTheme.colors.danger
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.notes_list_cancel))
            }
        }
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null
) {
    PharosListRow(
        title = title,
        subtitle = subtitle,
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange
            )
        },
        onClick = { onCheckedChange(!checked) }
    )
}

@Composable
private fun ThemeModeSegmentedSelector(
    selected: PharosThemeMode,
    onSelect: (PharosThemeMode) -> Unit
) {
    val systemLabel = stringResource(R.string.notes_settings_theme_system)
    val lightLabel = stringResource(R.string.notes_settings_theme_light)
    val darkLabel = stringResource(R.string.notes_settings_theme_dark)
    val amoledLabel = stringResource(R.string.notes_settings_theme_amoled)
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
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RowChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(TrailingIconSize)
    )
}
