package team.pharos.contacts

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.common.SupportLinks
import team.pharos.design.PharosAppAccent
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember(context) { PharosDesignPreferences(context) }
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            val dynamicColor = remember { prefs.dynamicColor }
            val haptics = rememberPharosHaptics(enabled = prefs.hapticsEnabled)

            PharosTheme(
                accent = PharosAppAccent.COBALT,
                mode = themeMode,
                dynamicColor = dynamicColor
            ) {
                PharosContactsLaunchScreen(
                    themeMode = themeMode,
                    onThemeModeChange = { next ->
                        themeMode = next
                        prefs.themeMode = next
                        haptics.tick()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PharosContactsLaunchScreen(
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val isRu = Locale.getDefault().language == "ru"
    var showAboutSheet by remember { mutableStateOf(false) }

    val appName = stringResource(R.string.app_name)
    val editionLabel = stringResource(
        if (BuildConfig.FLAVOR == "offline") R.string.edition_offline else R.string.edition_standard
    )

    PharosScaffold(
        topBar = {
            PharosTopBar(
                title = appName,
                subtitle = stringResource(R.string.app_tagline)
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
        ) {
            PharosGroupedSection(title = if (isRu) "Сведения и тема" else "Details & theme") {
                PharosListRow(title = if (isRu) "Издание" else "Edition", meta = editionLabel)
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(title = if (isRu) "Версия" else "Version", meta = BuildConfig.VERSION_NAME)
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = if (isRu) "Тема оформления" else "Appearance",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    ThemeModeSelectorRow(selected = themeMode, isRu = isRu, onSelect = onThemeModeChange)
                }
            }

            PharosGroupedSection(title = if (isRu) "Проект" else "Project") {
                PharosListRow(
                    title = if (isRu) "О приложении и лицензия" else "About & license",
                    trailing = {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = { showAboutSheet = true }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = if (isRu) "Поддержать Pharos Team" else "Support Pharos Team",
                    subtitle = SupportLinks.DONATION_URL,
                    trailing = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        if (!openExternalUrl(context, SupportLinks.DONATION_URL)) {
                            val message = if (isRu) "Ссылка скопирована" else "Link copied"
                            scope.launch { snackbarHostState.showSnackbar(message) }
                        }
                    }
                )
            }
        }
    }

    if (showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PharosAboutSupportContent(
                appName = appName,
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = { url ->
                    if (!openExternalUrl(context, url)) {
                        val message = if (isRu) "Ссылка скопирована" else "Link copied"
                        scope.launch { snackbarHostState.showSnackbar(message) }
                    }
                },
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    val message = if (isRu) "Скопировано" else "Copied"
                    scope.launch { snackbarHostState.showSnackbar(message) }
                }
            )
        }
    }
}

@Composable
private fun ThemeModeSelectorRow(
    selected: PharosThemeMode,
    isRu: Boolean,
    onSelect: (PharosThemeMode) -> Unit
) {
    val options = remember(isRu) {
        listOf(
            PharosThemeMode.SYSTEM to if (isRu) "Системная" else "System",
            PharosThemeMode.LIGHT to if (isRu) "Светлая" else "Light",
            PharosThemeMode.DARK to if (isRu) "Тёмная" else "Dark",
            PharosThemeMode.AMOLED to "AMOLED"
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { (mode, label) ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(if (isSelected) PharosTheme.colors.accentSoft else MaterialTheme.colorScheme.surface.copy(alpha = 0f))
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(mode) })
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
