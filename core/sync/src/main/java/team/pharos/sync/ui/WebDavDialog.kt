package team.pharos.sync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.ConfigurationCompat
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.providers.WebDavPreset

private val DialogMaxWidth = 520.dp
private val FieldShape = RoundedCornerShape(PharosCornerRadius.control)
private val DialogShape = RoundedCornerShape(PharosCornerRadius.sheet)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val TestSpinnerSize = 18.dp
private val ActionButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
internal const val WEBDAV_DIALOG_LARGE_FONT_SCALE: Float = 1.3f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebDavDialog(
    initialConfig: WebDavConfigDraft = WebDavConfigDraft(),
    testState: WebDavTestState = WebDavTestState.Idle,
    onDismiss: () -> Unit,
    onTestConnection: (WebDavConfigDraft) -> Unit,
    onSave: (WebDavConfigDraft) -> Unit,
    strings: SyncStrings = SyncStrings.defaultFor(
        ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
    )
) {
    val presets = remember(strings) { strings.webDavPresets() }
    var draft by remember(initialConfig) { mutableStateOf(initialConfig.withoutPassword()) }
    val passwordBuffer = remember(initialConfig) { WebDavPasswordBuffer(initialConfig.password) }
    var passwordVersion by remember(initialConfig) { mutableIntStateOf(0) }
    var passwordVisible by remember { mutableStateOf(false) }

    val passwordFieldValue = remember(passwordBuffer, passwordVersion) {
        passwordBuffer.snapshotForField()
    }

    fun clearPasswordState() {
        passwordVisible = false
        passwordVersion = passwordBuffer.clear()
        draft = draft.withoutPassword()
    }

    DisposableEffect(passwordBuffer) {
        onDispose {
            passwordVisible = false
            passwordBuffer.close()
            draft = draft.withoutPassword()
        }
    }

    val handleDismiss: () -> Unit = {
        try {
            clearPasswordState()
        } finally {
            onDismiss()
        }
    }

    val handleTestConnection: () -> Unit = {
        val passwordChars = passwordBuffer.copyChars()
        try {
            onTestConnection(sanitizeWebDavDraft(draft, passwordChars))
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    val handleSave: () -> Unit = {
        val passwordChars = passwordBuffer.copyChars()
        try {
            onSave(sanitizeWebDavDraft(draft, passwordChars))
        } finally {
            passwordChars.fill('\u0000')
            clearPasswordState()
        }
    }

    val selectedPreset = remember(draft.presetId) { WebDavPreset.fromId(draft.presetId) }
    val urlValidation = remember(draft.serverUrl, draft.allowInsecureLocalLan, strings) {
        validateWebDavUrl(
            rawUrl = draft.serverUrl,
            allowInsecureLocalLan = draft.allowInsecureLocalLan,
            strings = strings
        )
    }
    val isTesting = testState is WebDavTestState.Testing
    val canSubmit = draft.serverUrl.isNotBlank() && urlValidation == null && !isTesting
    val stackActions = shouldStackWebDavDialogActions(LocalDensity.current.fontScale)

    Dialog(
        onDismissRequest = handleDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.lg)
                .widthIn(max = DialogMaxWidth),
            shape = DialogShape,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(PharosSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.webDavTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    IconButton(
                        onClick = handleDismiss,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = strings.closeContentDescription,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = strings.webDavPresetsLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPreset == preset,
                            onClick = {
                                draft = applyWebDavPreset(draft, preset)
                            },
                            label = {
                                Text(
                                    text = strings.webDavPresetLabel(preset),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            shape = ChipShape,
                            modifier = Modifier.defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = draft.serverUrl,
                    onValueChange = { updated ->
                        draft = draft.copy(
                            serverUrl = updated,
                            presetId = WebDavPreset.resolveFromUrl(updated).id
                        )
                    },
                    label = {
                        Text(
                            text = strings.webDavUrlLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = strings.webDavUrlPlaceholder,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = draft.serverUrl.isNotBlank() && urlValidation != null,
                    supportingText = if (draft.serverUrl.isNotBlank() && urlValidation != null) {
                        {
                            Text(
                                text = urlValidation,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        autoCorrectEnabled = false
                    ),
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = draft.folderPath,
                    onValueChange = { updated ->
                        draft = draft.copy(folderPath = updated)
                    },
                    label = {
                        Text(
                            text = strings.webDavFolderLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = strings.webDavFolderPlaceholder,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = draft.username,
                    onValueChange = { updated ->
                        draft = draft.copy(username = updated)
                    },
                    label = {
                        Text(
                            text = strings.webDavUsernameLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = passwordFieldValue,
                    onValueChange = { updated ->
                        passwordVersion = passwordBuffer.update(updated)
                    },
                    label = {
                        Text(
                            text = strings.webDavPasswordLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { passwordVisible = !passwordVisible },
                            modifier = Modifier.defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                        ) {
                            Icon(
                                imageVector = if (passwordVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (passwordVisible) {
                                    strings.webDavHidePassword
                                } else {
                                    strings.webDavShowPassword
                                },
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .toggleable(
                            value = draft.allowInsecureLocalLan,
                            role = Role.Switch,
                            onValueChange = { checked ->
                                draft = draft.copy(allowInsecureLocalLan = checked)
                            }
                        )
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.webDavAllowLanHttp,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = strings.webDavAllowLanHttpSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Switch(
                        checked = draft.allowInsecureLocalLan,
                        onCheckedChange = null
                    )
                }

                WebDavTestFeedback(
                    testState = testState,
                    strings = strings
                )

                Spacer(modifier = Modifier.height(PharosSpacing.xxs))

                WebDavDialogActions(
                    stackActions = stackActions,
                    canSubmit = canSubmit,
                    testLabel = strings.webDavTestButton,
                    saveLabel = strings.webDavSaveButton,
                    onTestConnection = handleTestConnection,
                    onSave = handleSave
                )
            }
        }
    }
}

@Composable
private fun WebDavDialogActions(
    stackActions: Boolean,
    canSubmit: Boolean,
    testLabel: String,
    saveLabel: String,
    onTestConnection: () -> Unit,
    onSave: () -> Unit
) {
    val minTouchModifier = Modifier.defaultMinSize(
        minWidth = PharosSpacing.minTouchTarget,
        minHeight = PharosSpacing.minTouchTarget
    )
    if (stackActions) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Button(
                onClick = onSave,
                enabled = canSubmit,
                shape = FieldShape,
                contentPadding = ActionButtonPadding,
                modifier = Modifier.fillMaxWidth().then(minTouchModifier)
            ) {
                WebDavActionLabel(text = saveLabel)
            }
            OutlinedButton(
                onClick = onTestConnection,
                enabled = canSubmit,
                shape = FieldShape,
                contentPadding = ActionButtonPadding,
                modifier = Modifier.fillMaxWidth().then(minTouchModifier)
            ) {
                WebDavActionLabel(text = testLabel)
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onTestConnection,
                enabled = canSubmit,
                shape = FieldShape,
                contentPadding = ActionButtonPadding,
                modifier = Modifier.weight(1f).then(minTouchModifier)
            ) {
                WebDavActionLabel(text = testLabel)
            }
            Button(
                onClick = onSave,
                enabled = canSubmit,
                shape = FieldShape,
                contentPadding = ActionButtonPadding,
                modifier = Modifier.weight(1f).then(minTouchModifier)
            ) {
                WebDavActionLabel(text = saveLabel)
            }
        }
    }
}

@Composable
private fun WebDavActionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun WebDavTestFeedback(
    testState: WebDavTestState,
    strings: SyncStrings
) {
    val extended = PharosTheme.colors
    when (testState) {
        WebDavTestState.Idle -> Unit
        WebDavTestState.Testing -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(TestSpinnerSize),
                    strokeWidth = 2.dp,
                    color = extended.accentInk
                )
                Text(
                    text = strings.webDavTestingLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        is WebDavTestState.Success -> {
            Text(
                text = testState.message?.takeIf { it.isNotBlank() }
                    ?: strings.webDavTestSuccessDefault,
                style = MaterialTheme.typography.bodySmall,
                color = extended.success,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
        is WebDavTestState.Error -> {
            Text(
                text = testState.message,
                style = MaterialTheme.typography.bodySmall,
                color = extended.danger,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal fun shouldStackWebDavDialogActions(fontScale: Float): Boolean =
    fontScale.isFinite() && fontScale >= WEBDAV_DIALOG_LARGE_FONT_SCALE

internal fun applyWebDavPreset(
    draft: WebDavConfigDraft,
    preset: WebDavPreset
): WebDavConfigDraft = draft.copy(
    presetId = preset.id,
    serverUrl = if (preset.isCustom) draft.serverUrl else preset.defaultUrl,
    folderPath = preset.defaultFolder,
    allowInsecureLocalLan = if (preset.isCustom) draft.allowInsecureLocalLan else false
)

internal fun sanitizeWebDavDraft(
    draft: WebDavConfigDraft,
    passwordChars: CharArray? = null
): WebDavConfigDraft {
    val trimmedFolder = draft.folderPath.trim().ifEmpty { WebDavPreset.CUSTOM.defaultFolder }
    val normalizedFolder = if (trimmedFolder.startsWith('/')) trimmedFolder else "/$trimmedFolder"
    val normalizedUrl = draft.serverUrl.trim()
    val resolvedPreset = WebDavPreset.resolveFromUrl(normalizedUrl).takeUnless { it.isCustom }
        ?: WebDavPreset.fromId(draft.presetId)
    return draft.copy(
        presetId = resolvedPreset.id,
        serverUrl = normalizedUrl,
        folderPath = normalizedFolder,
        username = draft.username.trim(),
        password = if (passwordChars != null && passwordChars.isNotEmpty()) String(passwordChars) else ""
    )
}

internal fun validateWebDavUrl(
    rawUrl: String,
    allowInsecureLocalLan: Boolean,
    strings: SyncStrings
): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val uri = try {
        URI(trimmed)
    } catch (_: URISyntaxException) {
        return strings.webDavInvalidUrlError
    }
    if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
        return strings.webDavInvalidUrlError
    }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return strings.webDavInvalidUrlError
    val host = uri.host?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
        ?: return strings.webDavInvalidUrlError

    return when (scheme) {
        "https" -> null
        "http" -> if (allowInsecureLocalLan && HostAllowlist.isPrivateOrLoopbackHost(host)) {
            null
        } else {
            strings.webDavInsecureHttpError
        }
        else -> strings.webDavInvalidUrlError
    }
}
