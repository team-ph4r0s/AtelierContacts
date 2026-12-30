package team.pharos.calendar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.design.chrome.PharosOverlayHost
import team.pharos.design.chrome.PharosStateOverlayHost
import team.pharos.design.components.PharosAboutSupportContent
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.components.PharosUpdateChangelogDialog
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.NetworkAuditLogScreen
import team.pharos.sync.ui.SyncSetupScreen
import team.pharos.sync.ui.SyncSetupUiState

private val CalendarNavDialogChevronSize = 20.dp

@Composable
internal fun BoxScope.CalendarFullscreenOverlays(
    overlays: CalendarNavOverlayController,
    uiState: CalendarUiState,
    syncSetupState: SyncSetupUiState,
    auditEntries: List<NetworkAuditEntry>,
    isOfflineFlavor: Boolean,
    locale: Locale,
    haptics: PharosHaptics,
    snackbarHostState: SnackbarHostState,
    viewModel: CalendarViewModel,
    onPickSafFolder: () -> Unit,
    onShowNotice: (String) -> Unit
) {
    PharosOverlayHost(visible = overlays.showYearHeatmap) {
        BackHandler(enabled = overlays.showYearHeatmap) { overlays.showYearHeatmap = false }
        YearHeatmapScreen(
            year = uiState.displayedYear,
            occurrencesByDate = uiState.occurrencesByDate,
            startOnMonday = uiState.preferences.startOnMonday,
            onNavigateYear = { targetYear ->
                val delta = targetYear - uiState.displayedYear
                if (delta != 0) {
                    haptics.tick()
                    viewModel.navigateYear(delta)
                }
            },
            onSelectMonth = { yearMonth ->
                haptics.tick()
                viewModel.selectDate(yearMonth.atDay(1))
                viewModel.selectTab(PharosCalendarTab.MONTH)
                overlays.showYearHeatmap = false
            },
            onBack = { overlays.showYearHeatmap = false }
        )
    }

    PharosStateOverlayHost(
        targetState = overlays.editorOverlayState,
        contentKey = { it?.sessionKey }
    ) { editorState ->
        EventEditorScreen(
            initialEvent = editorState.initialEvent,
            initialDate = editorState.initialDate,
            initialStartMinutes = editorState.initialStartMinutes,
            calendars = uiState.calendars,
            defaultReminderMinutes = uiState.preferences.defaultReminderMinutes,
            onSave = { event ->
                haptics.tick()
                viewModel.saveEvent(event)
                overlays.dismissEditor()
            },
            onDelete = { event ->
                haptics.tick()
                viewModel.deleteEvent(event)
                overlays.dismissEditor()
            },
            onDismiss = overlays::dismissEditor
        )
    }

    PharosOverlayHost(visible = overlays.showHelpGuide) {
        BackHandler(enabled = overlays.showHelpGuide) { overlays.showHelpGuide = false }
        CalendarHelpGuideScreen(onBack = { overlays.showHelpGuide = false })
    }

    PharosOverlayHost(visible = overlays.showCloudSync) {
        BackHandler(enabled = overlays.showCloudSync) { overlays.showCloudSync = false }
        SyncSetupScreen(
            state = syncSetupState,
            onBack = { overlays.showCloudSync = false },
            onConnectGoogleDrive = {
                haptics.tick()
                onShowNotice(cloudSignInUnavailableMessage(isOfflineFlavor, locale))
            },
            onConnectYandexDisk = {
                haptics.tick()
                onShowNotice(cloudSignInUnavailableMessage(isOfflineFlavor, locale))
            },
            onOpenWebDavSetup = {
                haptics.tick()
                onShowNotice(cloudSignInUnavailableMessage(isOfflineFlavor, locale))
            },
            onPickSafFolder = {
                haptics.tick()
                onPickSafFolder()
            },
            onDisconnect = {
                haptics.warning()
                overlays.wipeSyncPassphrase()
                viewModel.disconnectSync()
            },
            onSyncNow = {
                haptics.tick()
                overlays.triggerSyncNow(syncSetupState, viewModel, onPickSafFolder)
            },
            onSetupPassphrase = {
                haptics.tick()
                overlays.syncAfterPassphrase = false
                overlays.passphraseDialogMode = CalendarPassphraseDialogMode.SYNC
            },
            onToggleWifiOnly = viewModel::toggleWifiOnly,
            onToggleChargingOnly = viewModel::toggleChargingOnly,
            onOpenConflicts = {
                haptics.tick()
                viewModel.refreshSyncState(passphraseConfigured = overlays.isSyncPassphraseConfigured)
            },
            onOpenAuditLog = {
                haptics.tick()
                overlays.showAuditLog = true
            }
        )
    }

    PharosOverlayHost(visible = overlays.showAuditLog) {
        BackHandler(enabled = overlays.showAuditLog) { overlays.showAuditLog = false }
        NetworkAuditLogScreen(
            entries = auditEntries,
            onBack = { overlays.showAuditLog = false },
            onClearLog = viewModel::clearAuditLog
        )
    }

    if (overlays.hasOverlayWithSnackbar) {
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarModalOverlays(
    overlays: CalendarNavOverlayController,
    uiState: CalendarUiState,
    appName: String,
    editionLabel: String,
    copiedMessage: String,
    updateInvalidUrlMsg: String,
    locale: Locale,
    haptics: PharosHaptics,
    viewModel: CalendarViewModel,
    onExportVault: () -> Unit,
    onImportVault: () -> Unit,
    onSkipUpdateRelease: (String) -> Unit,
    onOpenLinkWithFallback: (String) -> Unit,
    onShowNotice: (String) -> Unit
) {
    val context = LocalContext.current

    if (overlays.showCalendarManagerSheet) {
        ModalBottomSheet(
            onDismissRequest = { overlays.showCalendarManagerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarManagerSheetContent(
                calendars = uiState.calendars,
                showBirthdays = uiState.preferences.showBirthdays,
                showSystemCalendars = uiState.preferences.showSystemCalendars,
                onToggleCalendarVisibility = { calendar, visible ->
                    haptics.tick()
                    viewModel.toggleCalendarVisibility(calendar, visible)
                },
                onToggleShowBirthdays = { checked ->
                    haptics.tick()
                    viewModel.updatePreferences(uiState.preferences.copy(showBirthdays = checked))
                },
                onToggleShowSystemCalendars = { checked ->
                    haptics.tick()
                    viewModel.updatePreferences(uiState.preferences.copy(showSystemCalendars = checked))
                },
                onCreateCalendar = { name, colorArgb ->
                    haptics.tick()
                    viewModel.createLocalCalendar(name, colorArgb)
                },
                onUpdateCalendar = { calendar, name, colorArgb ->
                    haptics.tick()
                    viewModel.updateLocalCalendar(calendar, name, colorArgb)
                },
                onDeleteCalendar = { calendar ->
                    haptics.tick()
                    viewModel.deleteLocalCalendar(calendar)
                },
                onDismiss = { overlays.showCalendarManagerSheet = false }
            )
        }
    }

    if (overlays.showDatePickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { overlays.showDatePickerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CalendarDatePickerSheetContent(
                initialDate = uiState.selectedDate,
                onSelectDate = { chosen ->
                    haptics.tick()
                    viewModel.selectDate(chosen)
                    overlays.showDatePickerSheet = false
                },
                onDismiss = { overlays.showDatePickerSheet = false }
            )
        }
    }

    val currentOccurrence = overlays.selectedOccurrence
    if (currentOccurrence != null) {
        ModalBottomSheet(
            onDismissRequest = { overlays.selectedOccurrence = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            EventDetailSheetContent(
                occurrence = currentOccurrence,
                calendarName = uiState.calendars.firstOrNull {
                    it.id == currentOccurrence.event.calendarId
                }?.name,
                onToggleTask = { event ->
                    haptics.tick()
                    viewModel.toggleTaskCompleted(event)
                    overlays.selectedOccurrence = null
                },
                onEdit = { event ->
                    haptics.tick()
                    overlays.selectedOccurrence = null
                    overlays.openEditor(event, currentOccurrence.displayDate, null)
                },
                onDuplicate = { event ->
                    haptics.tick()
                    overlays.selectedOccurrence = null
                    viewModel.duplicateEvent(event)
                },
                onDelete = { event ->
                    haptics.tick()
                    overlays.selectedOccurrence = null
                    viewModel.deleteEvent(event)
                },
                onDismiss = { overlays.selectedOccurrence = null },
                onShowMessage = onShowNotice
            )
        }
    }

    if (overlays.showQuickEntrySheet) {
        ModalBottomSheet(
            onDismissRequest = { overlays.showQuickEntrySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            QuickEntrySheetContent(
                anchorDate = uiState.selectedDate,
                templates = uiState.templates,
                calendars = uiState.calendars,
                defaultReminderMinutes = uiState.preferences.defaultReminderMinutes,
                onSaveEvent = { event ->
                    haptics.tick()
                    viewModel.saveEvent(event)
                    overlays.showQuickEntrySheet = false
                },
                onOpenFullEditor = { prefill ->
                    haptics.tick()
                    overlays.showQuickEntrySheet = false
                    val cleanPrefill = prefill.copy(
                        id = "",
                        reminderMinutes = prefill.reminderMinutes?.takeIf { it >= 0 }
                    )
                    overlays.openEditor(cleanPrefill, uiState.selectedDate, null)
                },
                onSaveTemplate = viewModel::saveTemplate,
                onDeleteTemplate = viewModel::deleteTemplate,
                onDismiss = { overlays.showQuickEntrySheet = false }
            )
        }
    }

    if (overlays.showFreeSlotFinderSheet) {
        ModalBottomSheet(
            onDismissRequest = { overlays.showFreeSlotFinderSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            FreeSlotFinderSheetContent(
                occurrences = uiState.expandedOccurrences,
                anchorDate = uiState.selectedDate,
                onSelectSlot = { slot ->
                    haptics.tick()
                    overlays.showFreeSlotFinderSheet = false
                    val startZdt = Instant.ofEpochMilli(slot.startEpochMillis)
                        .atZone(ZoneId.systemDefault())
                    overlays.openEditor(
                        null,
                        startZdt.toLocalDate(),
                        startZdt.hour * 60 + startZdt.minute
                    )
                },
                onDismiss = { overlays.showFreeSlotFinderSheet = false }
            )
        }
    }

    if (overlays.showVaultBackupDialog) {
        CalendarVaultBackupActionDialog(
            onExport = {
                haptics.tick()
                overlays.showVaultBackupDialog = false
                onExportVault()
            },
            onImport = {
                haptics.tick()
                overlays.showVaultBackupDialog = false
                onImportVault()
            },
            onDismiss = { overlays.showVaultBackupDialog = false }
        )
    }

    val activePassphraseMode = overlays.passphraseDialogMode
    if (activePassphraseMode != null) {
        CalendarVaultPassphraseDialog(
            mode = activePassphraseMode,
            locale = locale,
            onDismiss = overlays::dismissPassphraseDialog,
            onConfirm = { chars -> overlays.confirmPassphrase(activePassphraseMode, chars, viewModel) }
        )
    }

    if (overlays.showAboutSheet) {
        ModalBottomSheet(
            onDismissRequest = { overlays.showAboutSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            PharosAboutSupportContent(
                appName = appName,
                versionName = BuildConfig.VERSION_NAME,
                editionLabel = editionLabel,
                onOpenUrl = onOpenLinkWithFallback,
                onCopyText = { label, text ->
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                    onShowNotice(copiedMessage)
                }
            )
        }
    }

    val activeUpdateRelease = overlays.pendingUpdateRelease
    if (activeUpdateRelease != null) {
        PharosUpdateChangelogDialog(
            currentVersion = BuildConfig.VERSION_NAME,
            releaseTitle = activeUpdateRelease.title.ifBlank { activeUpdateRelease.tagName },
            releaseVersion = activeUpdateRelease.versionName.ifBlank { activeUpdateRelease.tagName },
            publishedAt = activeUpdateRelease.publishedAtIso,
            changelogText = activeUpdateRelease.sanitizedChangelog,
            onOpenRelease = {
                val safeUrl = validateCalendarGitHubReleaseUrl(activeUpdateRelease.htmlUrl)
                overlays.pendingUpdateRelease = null
                if (safeUrl == null) {
                    onShowNotice(updateInvalidUrlMsg)
                } else {
                    onOpenLinkWithFallback(safeUrl)
                }
            },
            onSkipVersion = {
                onSkipUpdateRelease(activeUpdateRelease.tagName)
                overlays.pendingUpdateRelease = null
            },
            onDismiss = { overlays.pendingUpdateRelease = null }
        )
    }
}

@Composable
private fun CalendarVaultBackupActionDialog(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.cal_vault_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)) {
                Text(
                    text = stringResource(R.string.cal_vault_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PharosGroupedSection {
                    PharosListRow(
                        title = stringResource(R.string.cal_vault_action_export),
                        subtitle = stringResource(R.string.cal_vault_action_export_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(CalendarNavDialogChevronSize)
                            )
                        },
                        onClick = onExport
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.md)
                    PharosListRow(
                        title = stringResource(R.string.cal_vault_action_import),
                        subtitle = stringResource(R.string.cal_vault_action_import_desc),
                        trailing = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(CalendarNavDialogChevronSize)
                            )
                        },
                        onClick = onImport
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
    )
}

@Composable
private fun CalendarVaultPassphraseDialog(
    mode: CalendarPassphraseDialogMode,
    locale: Locale,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val minLength = CalendarSyncController.MIN_PASSPHRASE_LENGTH
    var passphrase by remember(mode) { mutableStateOf("") }
    var confirmPassphrase by remember(mode) { mutableStateOf("") }
    var visible by remember(mode) { mutableStateOf(false) }

    DisposableEffect(mode) {
        onDispose {
            passphrase = ""
            confirmPassphrase = ""
        }
    }

    val requiresConfirm = mode == CalendarPassphraseDialogMode.EXPORT_VAULT
    val requiresMinLength = mode != CalendarPassphraseDialogMode.IMPORT_VAULT
    val isTooShort = requiresMinLength && passphrase.isNotEmpty() && passphrase.length < minLength
    val isMismatch = requiresConfirm && confirmPassphrase.isNotEmpty() && passphrase != confirmPassphrase
    val isValid = when (mode) {
        CalendarPassphraseDialogMode.EXPORT_VAULT ->
            passphrase.length >= minLength && passphrase == confirmPassphrase
        CalendarPassphraseDialogMode.IMPORT_VAULT -> passphrase.isNotEmpty()
        CalendarPassphraseDialogMode.SYNC -> passphrase.length >= minLength
    }

    val titleRes = when (mode) {
        CalendarPassphraseDialogMode.EXPORT_VAULT -> R.string.cal_passphrase_export_title
        CalendarPassphraseDialogMode.IMPORT_VAULT -> R.string.cal_passphrase_import_title
        CalendarPassphraseDialogMode.SYNC -> R.string.cal_passphrase_sync_title
    }
    val bodyText = when (mode) {
        CalendarPassphraseDialogMode.EXPORT_VAULT -> pluralStringResource(
            R.plurals.cal_passphrase_export_body,
            minLength,
            minLength
        )
        CalendarPassphraseDialogMode.IMPORT_VAULT -> stringResource(R.string.cal_passphrase_import_body)
        CalendarPassphraseDialogMode.SYNC -> calendarNavLocalized(
            ru = "Хранится только в памяти для шифрования резервной копии синхронизации (минимум $minLength символов).",
            en = "Kept in memory only to encrypt your sync copy (at least $minLength characters).",
            locale = locale
        )
    }
    val confirmRes = when (mode) {
        CalendarPassphraseDialogMode.EXPORT_VAULT -> R.string.cal_passphrase_export_confirm
        CalendarPassphraseDialogMode.IMPORT_VAULT -> R.string.cal_passphrase_import_confirm
        CalendarPassphraseDialogMode.SYNC -> R.string.cal_passphrase_continue
    }

    val clearAndDismiss: () -> Unit = {
        passphrase = ""
        confirmPassphrase = ""
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = clearAndDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                PharosPrivacyShield(enabled = true)
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.cal_passphrase_label)) },
                    singleLine = true,
                    isError = isTooShort,
                    supportingText = if (isTooShort) {
                        { Text(pluralStringResource(R.plurals.cal_passphrase_min_length, minLength, minLength)) }
                    } else {
                        null
                    },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { visible = !visible },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = stringResource(
                                    if (visible) R.string.cal_passphrase_hide_cd else R.string.cal_passphrase_show_cd
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
                if (requiresConfirm) {
                    OutlinedTextField(
                        value = confirmPassphrase,
                        onValueChange = { confirmPassphrase = it },
                        label = { Text(stringResource(R.string.cal_passphrase_confirm_label)) },
                        singleLine = true,
                        isError = isMismatch,
                        supportingText = if (isMismatch) {
                            { Text(stringResource(R.string.cal_passphrase_mismatch)) }
                        } else {
                            null
                        },
                        visualTransformation = if (visible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = {
                    val chars = passphrase.toCharArray()
                    passphrase = ""
                    confirmPassphrase = ""
                    try {
                        onConfirm(chars)
                    } finally {
                        chars.fill('\u0000')
                    }
                }
            ) {
                Text(stringResource(confirmRes))
            }
        },
        dismissButton = {
            TextButton(onClick = clearAndDismiss) {
                Text(stringResource(R.string.editor_action_cancel))
            }
        }
    )
}
