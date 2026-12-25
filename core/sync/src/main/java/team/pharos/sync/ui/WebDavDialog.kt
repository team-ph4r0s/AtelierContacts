package team.pharos.sync.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.sync.network.HostAllowlist

private val DialogMaxWidth = 520.dp
private val FieldShape = RoundedCornerShape(PharosCornerRadius.control)
private val DialogShape = RoundedCornerShape(PharosCornerRadius.sheet)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val TestSpinnerSize = 18.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebDavDialog(
    initialConfig: WebDavConfigDraft = WebDavConfigDraft(),
    testState: WebDavTestState = WebDavTestState.Idle,
    onDismiss: () -> Unit,
    onTestConnection: (WebDavConfigDraft) -> Unit,
    onSave: (WebDavConfigDraft) -> Unit,
    strings: SyncStrings = remember { SyncStrings.defaultFor() }
) {
    val presets = remember(strings) { strings.webDavPresets() }
    var draft by remember(initialConfig) { mutableStateOf(initialConfig) }
    var passwordVisible by remember { mutableStateOf(false) }

    val urlValidation = remember(draft.serverUrl, draft.allowInsecureLocalLan, strings) {
        validateWebDavUrl(
            rawUrl = draft.serverUrl,
            allowInsecureLocalLan = draft.allowInsecureLocalLan,
            strings = strings
        )
    }
    val isTesting = testState is WebDavTestState.Testing
    val canSubmit = draft.serverUrl.isNotBlank() && urlValidation == null && !isTesting

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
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
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = draft.presetId == preset.id,
                            onClick = {
                                draft = draft.copy(
                                    presetId = preset.id,
                                    serverUrl = if (preset.id == WEBDAV_PRESET_CUSTOM) {
                                        draft.serverUrl
                                    } else {
                                        preset.defaultUrl
                                    },
                                    folderPath = preset.defaultFolder,
                                    allowInsecureLocalLan = if (preset.id == WEBDAV_PRESET_CUSTOM) {
                                        draft.allowInsecureLocalLan
                                    } else {
                                        false
                                    }
                                )
                            },
                            label = {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            },
                            shape = ChipShape,
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        )
                    }
                }

                OutlinedTextField(
                    value = draft.serverUrl,
                    onValueChange = { updated ->
                        draft = draft.copy(serverUrl = updated, presetId = resolvePresetId(updated, presets))
                    },
                    label = { Text(text = strings.webDavUrlLabel) },
                    placeholder = { Text(text = strings.webDavUrlPlaceholder) },
                    singleLine = true,
                    isError = draft.serverUrl.isNotBlank() && urlValidation != null,
                    supportingText = if (draft.serverUrl.isNotBlank() && urlValidation != null) {
                        { Text(text = urlValidation) }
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
                    label = { Text(text = strings.webDavFolderLabel) },
                    placeholder = { Text(text = strings.webDavFolderPlaceholder) },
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
                    label = { Text(text = strings.webDavUsernameLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    shape = FieldShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = draft.password,
                    onValueChange = { updated ->
                        draft = draft.copy(password = updated)
                    },
                    label = { Text(text = strings.webDavPasswordLabel) },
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
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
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
                        .clickable(role = Role.Switch) {
                            draft = draft.copy(allowInsecureLocalLan = !draft.allowInsecureLocalLan)
                        }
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
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.webDavAllowLanHttpSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.allowInsecureLocalLan,
                        onCheckedChange = { checked ->
                            draft = draft.copy(allowInsecureLocalLan = checked)
                        }
                    )
                }

                WebDavTestFeedback(
                    testState = testState,
                    strings = strings
                )

                Spacer(modifier = Modifier.height(PharosSpacing.xxs))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { onTestConnection(draft.sanitized()) },
                        enabled = canSubmit,
                        shape = FieldShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = strings.webDavTestButton,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                    Button(
                        onClick = { onSave(draft.sanitized()) },
                        enabled = canSubmit,
                        shape = FieldShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = strings.webDavSaveButton,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        is WebDavTestState.Success -> {
            Text(
                text = testState.message?.takeIf { it.isNotBlank() }
                    ?: strings.webDavTestSuccessDefault,
                style = MaterialTheme.typography.bodySmall,
                color = extended.success
            )
        }
        is WebDavTestState.Error -> {
            Text(
                text = testState.message,
                style = MaterialTheme.typography.bodySmall,
                color = extended.danger
            )
        }
    }
}

private fun WebDavConfigDraft.sanitized(): WebDavConfigDraft {
    val trimmedFolder = folderPath.trim().ifEmpty { "/Pharos" }
    val normalizedFolder = if (trimmedFolder.startsWith('/')) trimmedFolder else "/$trimmedFolder"
    return copy(
        serverUrl = serverUrl.trim(),
        folderPath = normalizedFolder,
        username = username.trim()
    )
}

private fun resolvePresetId(
    rawUrl: String,
    presets: List<WebDavPreset>
): String {
    val trimmed = rawUrl.trim()
    val match = presets.firstOrNull { preset ->
        preset.id != WEBDAV_PRESET_CUSTOM && trimmed.equals(preset.defaultUrl, ignoreCase = true)
    }
    return match?.id ?: WEBDAV_PRESET_CUSTOM
}

private fun validateWebDavUrl(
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
    if (uri.rawUserInfo != null) {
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
