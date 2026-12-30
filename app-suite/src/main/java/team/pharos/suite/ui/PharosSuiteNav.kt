package team.pharos.suite.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.common.SupportLinks
import team.pharos.design.chrome.PharosNavItem
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.openExternalUrl
import team.pharos.design.haptics.LocalPharosHaptics
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.theme.PharosThemeMode
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTabContainer
import team.pharos.suite.BuildConfig
import team.pharos.suite.R
import team.pharos.suite.catalog.SuiteCatalog

private const val ALLOWED_GITHUB_HOST = "github.com"
private const val ALLOWED_GITHUB_ORG = "team-ph4r0s"
private const val MAX_GITHUB_URL_LENGTH = 512
private const val SUITE_APP_DISPLAY_NAME = "Pharos Suite"
private val NAV_REPO_SEGMENT_REGEX = Regex("^[A-Za-z0-9._-]+$")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PharosSuiteApp(
    viewModel: SuiteViewModel,
    themeMode: PharosThemeMode,
    onThemeModeChange: (PharosThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    hapticsEnabled: Boolean,
    onHapticsEnabledChange: (Boolean) -> Unit,
    screenProtectionEnabled: Boolean,
    onScreenProtectionChange: (Boolean) -> Unit,
    haptics: PharosHaptics
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = configuration.locales.takeIf { !it.isEmpty }?.get(0) ?: Locale.getDefault()
    val isRu = locale.language.equals("ru", ignoreCase = true)

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    var showHelpGuide by rememberSaveable { mutableStateOf(false) }
    var showAboutSheet by rememberSaveable { mutableStateOf(false) }

    val showMessage: (String) -> Unit = { message ->
        scope.launch { snackbarHostState.showSnackbar(message) }
    }

    val copiedMessage = stringResource(R.string.suite_snackbar_copied)
    val invalidLinkMessage = if (isRu) {
        "Ссылка заблокирована: разрешены только репозитории team-ph4r0s на GitHub"
    } else {
        "Link blocked: only team-ph4r0s GitHub URLs are allowed"
    }
    val openLinkFailedMessage = if (isRu) {
        "Не удалось открыть браузер. Ссылка скопирована"
    } else {
        "Could not open browser. Link copied"
    }
    val openSettingsFailedMessage = if (isRu) {
        "Не удалось открыть системные настройки"
    } else {
        "Could not open system settings"
    }
    val notificationsDeniedMessage = if (isRu) {
        "Разрешение на уведомления не выдано. Включить можно в настройках Android"
    } else {
        "Notification permission was not granted. You can enable it in Android settings"
    }

    val openGitHubUrl: (String) -> Unit = { rawUrl ->
        val safeUrl = validateGitHubOrgUrl(rawUrl)
        if (safeUrl == null) {
            showMessage(invalidLinkMessage)
        } else if (!openExternalUrl(context, safeUrl)) {
            showMessage(openLinkFailedMessage)
        }
    }

    val openAboutUrl: (String) -> Unit = { rawUrl ->
        val safeUrl = validateAboutUrl(rawUrl)
        if (safeUrl == null) {
            showMessage(invalidLinkMessage)
        } else if (!openExternalUrl(context, safeUrl)) {
            showMessage(openLinkFailedMessage)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setNotificationsEnabled(granted)
        if (!granted) {
            showMessage(notificationsDeniedMessage)
        }
    }

    val onNotificationsChange: (Boolean) -> Unit = { enabled ->
        haptics.tick()
        if (!enabled) {
            viewModel.setNotificationsEnabled(false)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.setNotificationsEnabled(true)
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.setNotificationsEnabled(true)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val raw = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(localizeStatusMessage(raw, isRu))
        viewModel.clearStatusMessage()
    }

    val catalogTabLabel = if (isRu) "Приложения" else "Apps"
    val updatesTabLabel = stringResource(R.string.suite_tab_updates)
    val settingsTabLabel = stringResource(R.string.suite_tab_settings)
    val updateBadgeCount = if (uiState.updateCount > 0) uiState.updateCount else 0

    val navItems = remember(catalogTabLabel, updatesTabLabel, settingsTabLabel, updateBadgeCount) {
        listOf(
            PharosNavItem(
                id = SuiteTab.CATALOG.name,
                label = catalogTabLabel,
                icon = Icons.Rounded.Apps
            ),
            PharosNavItem(
                id = SuiteTab.UPDATES.name,
                label = updatesTabLabel,
                icon = Icons.Rounded.SystemUpdate,
                badgeCount = updateBadgeCount
            ),
            PharosNavItem(
                id = SuiteTab.SETTINGS.name,
                label = settingsTabLabel,
                icon = Icons.Rounded.Settings
            )
        )
    }

    val selectedItem = remember(uiState.selectedAppId, uiState.apps, uiState.hubState) {
        val id = uiState.selectedAppId ?: return@remember null
        if (id == SuiteCatalog.HUB.id) {
            uiState.hubState
        } else {
            uiState.apps.firstOrNull { it.entry.id == id }
        }
    }

    val hasOverlayScreen = selectedItem != null || showHelpGuide

    val handlePrimaryAction: (SuiteAppItemState) -> Unit = { item ->
        haptics.tick()
        val isHub = item.entry.id == SuiteCatalog.HUB.id
        if (item.installed.isInstalled && !item.hasUpdate) {
            if (isHub) {
                viewModel.selectApp(item.entry.id)
            } else if (!viewModel.launchApp(item.entry.packageId)) {
                viewModel.selectApp(item.entry.id)
            }
        } else {
            viewModel.installOrUpdate(item.entry.id, item.selectedEdition)
        }
    }

    CompositionLocalProvider(LocalPharosHaptics provides haptics) {
        Box(modifier = Modifier.fillMaxSize()) {
            PharosScaffold(
                topBar = {
                    if (uiState.activeTab == SuiteTab.SETTINGS) {
                        PharosTopBar(
                            title = settingsTabLabel,
                            showBottomHairline = true
                        )
                    }
                },
                snackbarHost = {
                    if (!hasOverlayScreen) {
                        SnackbarHost(hostState = snackbarHostState)
                    }
                },
                navItems = navItems,
                selectedNavId = uiState.activeTab.name,
                onNavSelect = { id ->
                    val target = SuiteTab.entries.firstOrNull { it.name == id }
                        ?: return@PharosScaffold
                    if (target != uiState.activeTab) {
                        haptics.tick()
                        viewModel.setActiveTab(target)
                    }
                }
            ) { innerPadding ->
                PharosTabContainer(
                    selectedTab = uiState.activeTab,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { tab ->
                    when (tab) {
                        SuiteTab.CATALOG -> {
                            CatalogScreen(
                                uiState = uiState,
                                isRu = isRu,
                                onRefresh = {
                                    haptics.tick()
                                    viewModel.checkForUpdates(force = true)
                                },
                                onFilterChange = { filter ->
                                    haptics.tick()
                                    viewModel.setCatalogFilter(filter)
                                },
                                onAppClick = { appId ->
                                    haptics.tick()
                                    viewModel.selectApp(appId)
                                },
                                onPrimaryAction = handlePrimaryAction,
                                onCancelInstall = { appId ->
                                    haptics.warning()
                                    viewModel.cancelInstall(appId)
                                },
                                onOpenHelp = {
                                    haptics.tick()
                                    showHelpGuide = true
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        SuiteTab.UPDATES -> {
                            UpdatesAndChangelogScreen(
                                uiState = uiState,
                                isRu = isRu,
                                onCheckUpdates = {
                                    haptics.tick()
                                    viewModel.checkForUpdates(force = true)
                                },
                                onUpdateAll = {
                                    haptics.confirm()
                                    viewModel.updateAll()
                                },
                                onAppClick = { appId ->
                                    haptics.tick()
                                    viewModel.selectApp(appId)
                                },
                                onSelectChangelogApp = { appId ->
                                    haptics.tick()
                                    viewModel.selectChangelogApp(appId)
                                },
                                onIntervalChange = { interval ->
                                    haptics.tick()
                                    viewModel.setUpdateInterval(interval)
                                },
                                onOpenGitHub = openGitHubUrl,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        SuiteTab.SETTINGS -> {
                            SuiteSettingsScreen(
                                uiState = uiState,
                                themeMode = themeMode,
                                onThemeModeChange = onThemeModeChange,
                                dynamicColor = dynamicColor,
                                onDynamicColorChange = onDynamicColorChange,
                                hapticsEnabled = hapticsEnabled,
                                onHapticsEnabledChange = onHapticsEnabledChange,
                                screenProtectionEnabled = screenProtectionEnabled,
                                onScreenProtectionChange = onScreenProtectionChange,
                                isRu = isRu,
                                onDefaultEditionChange = { edition ->
                                    haptics.tick()
                                    viewModel.setDefaultEdition(edition)
                                },
                                onIntervalChange = { interval ->
                                    haptics.tick()
                                    viewModel.setUpdateInterval(interval)
                                },
                                onNotificationsChange = onNotificationsChange,
                                onClearCache = {
                                    haptics.tick()
                                    viewModel.clearDownloadCache()
                                },
                                onRefreshAuditLog = {
                                    haptics.tick()
                                    viewModel.refreshAuditLog()
                                },
                                onClearAuditLog = {
                                    haptics.warning()
                                    viewModel.clearAuditLog()
                                },
                                onOpenHelp = {
                                    haptics.tick()
                                    showHelpGuide = true
                                },
                                onOpenAbout = {
                                    haptics.tick()
                                    showAboutSheet = true
                                },
                                onRequestInstallPermission = {
                                    haptics.tick()
                                    viewModel.showInstallPermissionSheet()
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            PharosStateOverlayHost(
                targetState = selectedItem,
                contentKey = { it?.entry?.id }
            ) { item ->
                BackHandler(enabled = !showHelpGuide) {
                    viewModel.selectApp(null)
                }
                AppDetailSheet(
                    item = item,
                    canInstallPackages = uiState.canInstallPackages,
                    isRu = isRu,
                    onDismiss = { viewModel.selectApp(null) },
                    onSelectEdition = { edition ->
                        haptics.tick()
                        viewModel.selectEdition(item.entry.id, edition)
                    },
                    onInstallOrUpdate = { edition ->
                        haptics.confirm()
                        viewModel.installOrUpdate(item.entry.id, edition)
                    },
                    onCancelInstall = {
                        haptics.warning()
                        viewModel.cancelInstall(item.entry.id)
                    },
                    onLaunchApp = {
                        haptics.tick()
                        if (!viewModel.launchApp(item.entry.packageId)) {
                            showMessage(
                                if (isRu) {
                                    "Не удалось открыть ${item.entry.displayName}"
                                } else {
                                    "Could not open ${item.entry.displayName}"
                                }
                            )
                        }
                    },
                    onRequestInstallPermission = {
                        haptics.tick()
                        viewModel.showInstallPermissionSheet()
                    },
                    onOpenGitHub = openGitHubUrl,
                    modifier = Modifier.fillMaxSize()
                )
            }

            PharosOverlayHost(visible = showHelpGuide) {
                BackHandler(enabled = showHelpGuide) {
                    showHelpGuide = false
                }
                SuiteHelpGuideScreen(
                    isRu = isRu,
                    onBack = { showHelpGuide = false },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (hasOverlayScreen) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                )
            }
        }

        if (uiState.showInstallPermissionSheet) {
            InstallPermissionSheet(
                onOpenSettings = {
                    haptics.confirm()
                    viewModel.dismissInstallPermissionSheet()
                    if (!viewModel.openInstallPermissionSettings()) {
                        showMessage(openSettingsFailedMessage)
                    }
                },
                onDismiss = {
                    haptics.tick()
                    viewModel.dismissInstallPermissionSheet()
                }
            )
        }

        if (showAboutSheet) {
            val editionLabel = stringResource(R.string.edition_standard)
            ModalBottomSheet(
                onDismissRequest = { showAboutSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                PharosAboutSupportContent(
                    appName = SUITE_APP_DISPLAY_NAME,
                    versionName = BuildConfig.VERSION_NAME,
                    editionLabel = editionLabel,
                    onOpenUrl = openAboutUrl,
                    onCopyText = { label, text ->
                        copyPlainText(context, label, text)
                        showMessage(copiedMessage)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InstallPermissionSheet(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val actionShape = RoundedCornerShape(PharosCornerRadius.control)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.lg)
                .padding(bottom = PharosSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Text(
                    text = stringResource(R.string.suite_perm_sheet_title),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.suite_perm_sheet_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                PermissionPointRow(
                    icon = Icons.Rounded.CheckCircleOutline,
                    text = stringResource(R.string.suite_perm_sheet_point_choice)
                )
                PermissionPointRow(
                    icon = Icons.Rounded.VerifiedUser,
                    text = stringResource(R.string.suite_perm_sheet_point_verify)
                )
                PermissionPointRow(
                    icon = Icons.Rounded.Settings,
                    text = stringResource(R.string.suite_perm_sheet_point_revoke)
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xxs))

            Button(
                onClick = onOpenSettings,
                shape = actionShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.suite_action_open_settings),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onDismiss,
                shape = actionShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.suite_action_later),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun PermissionPointRow(
    icon: ImageVector,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PharosTheme.colors.accentInk,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

internal fun validateGitHubOrgUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_GITHUB_URL_LENGTH) return null
    if (trimmed.any { ch ->
            ch.isWhitespace() ||
                ch.isISOControl() ||
                ch == '\\' ||
                ch == '\u061C' ||
                ch in '\u200B'..'\u200F' ||
                ch in '\u202A'..'\u202E' ||
                ch in '\u2066'..'\u2069' ||
                ch == '\uFEFF'
        }
    ) {
        return null
    }
    val lower = trimmed.lowercase(Locale.ROOT)
    if ("%2e" in lower || "%2f" in lower || "%5c" in lower || "%00" in lower || "%0a" in lower || "%0d" in lower) {
        return null
    }
    val uri = try {
        URI(trimmed)
    } catch (_: URISyntaxException) {
        return null
    }
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    if (host != ALLOWED_GITHUB_HOST || host.endsWith('.')) return null
    val rawAuthority = uri.rawAuthority ?: return null
    if (uri.rawUserInfo != null || '@' in rawAuthority || rawAuthority.endsWith(':')) return null
    if (uri.port != -1) return null
    if (uri.rawQuery != null || uri.rawFragment != null) return null
    val rawPath = uri.rawPath ?: return null
    if ("//" in rawPath || ".." in rawPath) return null
    val segments = rawPath.split('/').filter { it.isNotEmpty() }
    if (segments.size < 2 || !segments[0].equals(ALLOWED_GITHUB_ORG, ignoreCase = true)) return null
    if (!NAV_REPO_SEGMENT_REGEX.matches(segments[1]) || segments.any { it == "." || it == ".." }) return null
    return "https://$ALLOWED_GITHUB_HOST$rawPath"
}

internal fun validateAboutUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed == SupportLinks.DONATION_URL || trimmed == SupportLinks.ORG_URL) {
        return trimmed
    }
    return validateGitHubOrgUrl(trimmed)
}

private fun localizeStatusMessage(raw: String, isRu: Boolean): String = when (raw) {
    "Unable to refresh releases" -> if (isRu) {
        "Не удалось обновить список релизов"
    } else {
        raw
    }
    "Download cache cleared" -> if (isRu) {
        "Кэш загрузок очищен"
    } else {
        raw
    }
    "Cache is already empty" -> if (isRu) {
        "Кэш уже пуст"
    } else {
        raw
    }
    else -> raw
}

private fun copyPlainText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
