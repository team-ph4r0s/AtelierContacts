package team.pharos.files.remote.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Arrays
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.HostKeyVerificationResult
import team.pharos.files.remote.MAX_DOMAIN_LENGTH
import team.pharos.files.remote.MAX_HOST_LENGTH
import team.pharos.files.remote.MAX_LABEL_LENGTH
import team.pharos.files.remote.MAX_PATH_LENGTH
import team.pharos.files.remote.MAX_SHARE_NAME_LENGTH
import team.pharos.files.remote.MAX_USERNAME_LENGTH
import team.pharos.files.remote.RemoteAuditAdapter
import team.pharos.files.remote.RemoteAuthMode
import team.pharos.files.remote.RemoteClientFactory
import team.pharos.files.remote.RemoteConnectionStore
import team.pharos.files.remote.RemoteOpResult
import team.pharos.files.remote.RemoteProfile
import team.pharos.files.remote.RemoteProtocol
import team.pharos.files.remote.RemoteSaveResult
import team.pharos.files.remote.RemoteSecret
import team.pharos.files.remote.RemoteSecretResult
import team.pharos.files.remote.RemoteStorageClient
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.SshKeyMetadata
import team.pharos.files.remote.TofuHostKeyStore
import team.pharos.files.remote.validateProfile

private val ProgressSize = 18.dp
private val ProgressStroke = 2.dp
private val StatusIconSize = 18.dp
private val NoteIconSize = 14.dp

private sealed class ConnectionTestBanner {
    data class Success(val text: String) : ConnectionTestBanner()
    data class Error(val text: String) : ConnectionTestBanner()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteConnectionEditorSheet(
    existingProfile: RemoteProfile?,
    connectionStore: RemoteConnectionStore,
    sshKeyManager: SshKeyManager,
    tofuStore: TofuHostKeyStore,
    auditAdapter: RemoteAuditAdapter,
    onSaved: (RemoteProfile) -> Unit,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var label by remember(existingProfile?.id) { mutableStateOf(existingProfile?.label.orEmpty()) }
    var protocol by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.protocol ?: RemoteProtocol.SFTP)
    }
    var host by remember(existingProfile?.id) { mutableStateOf(existingProfile?.host.orEmpty()) }
    var portText by remember(existingProfile?.id) {
        mutableStateOf((existingProfile?.port ?: RemoteProtocol.SFTP.defaultPort).toString())
    }
    var basePath by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.basePath ?: "/")
    }
    var username by remember(existingProfile?.id) { mutableStateOf(existingProfile?.username.orEmpty()) }
    var domain by remember(existingProfile?.id) { mutableStateOf(existingProfile?.domain.orEmpty()) }
    var shareName by remember(existingProfile?.id) { mutableStateOf(existingProfile?.shareName.orEmpty()) }
    var requireSmbEncryption by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.requireSmbEncryption ?: true)
    }
    var allowPlaintextFtp by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.allowPlaintextFtp ?: false)
    }
    var authMode by remember(existingProfile?.id) {
        mutableStateOf(existingProfile?.authMode ?: RemoteAuthMode.PASSWORD)
    }
    var selectedSshKeyId by remember(existingProfile?.id) { mutableStateOf(existingProfile?.sshKeyId) }
    var availableKeys by remember { mutableStateOf<List<SshKeyMetadata>>(emptyList()) }
    var keyDropdownExpanded by remember { mutableStateOf(false) }

    // Credentials are strictly kept in remember as CharArray (NEVER rememberSaveable) and wiped on dispose.
    val passwordState = remember(existingProfile?.id) { mutableStateOf(CharArray(0)) }
    val tokenState = remember(existingProfile?.id) { mutableStateOf(CharArray(0)) }
    val passphraseState = remember(existingProfile?.id) { mutableStateOf(CharArray(0)) }
    var passwordBuf by passwordState
    var tokenBuf by tokenState
    var passphraseBuf by passphraseState
    var secretVisible by remember(existingProfile?.id) { mutableStateOf(false) }

    var testing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var pinningHostKey by remember { mutableStateOf(false) }
    var testBanner by remember { mutableStateOf<ConnectionTestBanner?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var activeHostChallenge by remember { mutableStateOf<HostKeyVerificationResult?>(null) }
    val testGeneration = remember { AtomicLong(0L) }
    val activeTestClientRef = remember { AtomicReference<RemoteStorageClient?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }

    fun cancelConnectionTest() {
        testGeneration.incrementAndGet()
        val jobToCancel = testJob
        testJob = null
        val clientToClose = activeTestClientRef.getAndSet(null)
        testing = false
        jobToCancel?.cancel()
        closeClientAsync(clientToClose)
    }

    fun clearSecrets() {
        Arrays.fill(passwordState.value, '\u0000')
        Arrays.fill(tokenState.value, '\u0000')
        Arrays.fill(passphraseState.value, '\u0000')
        passwordState.value = CharArray(0)
        tokenState.value = CharArray(0)
        passphraseState.value = CharArray(0)
        secretVisible = false
    }

    fun clearUnusedSecrets(activeMode: RemoteAuthMode) {
        if (activeMode != RemoteAuthMode.PASSWORD && passwordState.value.isNotEmpty()) {
            Arrays.fill(passwordState.value, '\u0000')
            passwordState.value = CharArray(0)
        }
        if (activeMode != RemoteAuthMode.BEARER_TOKEN && tokenState.value.isNotEmpty()) {
            Arrays.fill(tokenState.value, '\u0000')
            tokenState.value = CharArray(0)
        }
        if (activeMode != RemoteAuthMode.SSH_KEY && passphraseState.value.isNotEmpty()) {
            Arrays.fill(passphraseState.value, '\u0000')
            passphraseState.value = CharArray(0)
        }
    }

    DisposableEffect(passwordState, tokenState, passphraseState) {
        onDispose {
            testGeneration.incrementAndGet()
            val jobToCancel = testJob
            testJob = null
            val clientToClose = activeTestClientRef.getAndSet(null)
            jobToCancel?.cancel()
            closeClientAsync(clientToClose)
            Arrays.fill(passwordState.value, '\u0000')
            Arrays.fill(tokenState.value, '\u0000')
            Arrays.fill(passphraseState.value, '\u0000')
            passwordState.value = CharArray(0)
            tokenState.value = CharArray(0)
            passphraseState.value = CharArray(0)
        }
    }

    LaunchedEffect(sshKeyManager) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { sshKeyManager.listKeys() }.getOrElse { emptyList() }
        }
        availableKeys = loaded
        if (selectedSshKeyId == null && loaded.isNotEmpty()) {
            selectedSshKeyId = loaded.first().id
        }
    }

    fun buildCandidateProfile(): Result<RemoteProfile> {
        val parsedPort = portText.trim().toIntOrNull()
            ?: return Result.failure(
                IllegalArgumentException(
                    if (isRu) "Укажите корректный порт (1–65535)." else "Enter a valid port (1–65535)."
                )
            )
        if (protocol == RemoteProtocol.FTP && !allowPlaintextFtp) {
            return Result.failure(
                IllegalArgumentException(
                    if (isRu) {
                        "Подтвердите, что согласны использовать незашифрованный FTP."
                    } else {
                        "Confirm that you accept the risk of unencrypted FTP."
                    }
                )
            )
        }
        val now = System.currentTimeMillis().coerceAtLeast(0L)
        val rawProfile = RemoteProfile(
            id = existingProfile?.id ?: UUID.randomUUID().toString(),
            label = label.trim(),
            protocol = protocol,
            host = host.trim(),
            port = parsedPort,
            basePath = basePath.trim().ifEmpty { "/" },
            username = if (authMode == RemoteAuthMode.GUEST) "" else username.trim(),
            authMode = authMode,
            sshKeyId = if (authMode == RemoteAuthMode.SSH_KEY) selectedSshKeyId else null,
            domain = if (protocol == RemoteProtocol.SMB) domain.trim() else "",
            shareName = if (protocol == RemoteProtocol.SMB) shareName.trim() else "",
            allowPlaintextFtp = protocol == RemoteProtocol.FTP && allowPlaintextFtp,
            requireSmbEncryption = requireSmbEncryption,
            createdAtMillis = existingProfile?.createdAtMillis ?: now,
            updatedAtMillis = now
        )
        return runCatching { validateProfile(rawProfile) }.recoverCatching {
            throw IllegalArgumentException(
                if (isRu) {
                    "Проверьте название, адрес сервера, порт и папку."
                } else {
                    "Check the name, server address, port, and folder path."
                }
            )
        }
    }

    fun buildSecretCopyOrNull(): RemoteSecret? = when (authMode) {
        RemoteAuthMode.PASSWORD -> if (passwordBuf.isEmpty()) null else RemoteSecret(password = passwordBuf.copyOf())
        RemoteAuthMode.BEARER_TOKEN -> if (tokenBuf.isEmpty()) null else RemoteSecret(token = tokenBuf.copyOf())
        RemoteAuthMode.SSH_KEY -> if (passphraseBuf.isEmpty()) null else RemoteSecret(passphrase = passphraseBuf.copyOf())
        RemoteAuthMode.GUEST -> null
    }

    fun credentialsContextMatches(
        existing: RemoteProfile,
        candidate: RemoteProfile
    ): Boolean {
        return existing.host.equals(candidate.host, ignoreCase = true) &&
            existing.port == candidate.port &&
            existing.protocol == candidate.protocol &&
            existing.authMode == candidate.authMode
    }

    fun runConnectionTest(profileToTest: RemoteProfile) {
        if (testing || saving) return
        val gen = testGeneration.incrementAndGet()
        testing = true
        validationError = null
        testBanner = null
        val enteredSecret = buildSecretCopyOrNull()
        testJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    var secretToUse = enteredSecret
                    var loadedFromStore = false
                    var client: RemoteStorageClient? = null
                    var cancelHandle: DisposableHandle? = null
                    try {
                        if (secretToUse == null &&
                            existingProfile != null &&
                            profileToTest.authMode != RemoteAuthMode.GUEST &&
                            credentialsContextMatches(existingProfile, profileToTest)
                        ) {
                            when (val stored = connectionStore.getSecret(existingProfile.id)) {
                                is RemoteSecretResult.Success -> {
                                    secretToUse = stored.secret
                                    loadedFromStore = true
                                }
                                else -> Unit
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        val created = RemoteClientFactory.create(
                            profile = profileToTest,
                            secret = secretToUse,
                            sshKeyManager = sshKeyManager,
                            tofuStore = tofuStore,
                            auditAdapter = auditAdapter
                        )
                        client = created
                        if (gen == testGeneration.get()) {
                            activeTestClientRef.set(created)
                        } else {
                            runCatching { created.close() }
                        }
                        cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                            if (cause != null) {
                                closeClientAsync(created)
                            }
                        }
                        currentCoroutineContext().ensureActive()
                        created.testConnection()
                    } finally {
                        cancelHandle?.dispose()
                        if (client != null) {
                            activeTestClientRef.compareAndSet(client, null)
                            try {
                                client.close()
                            } catch (_: Throwable) {
                                // Best-effort close.
                            }
                        }
                        if (loadedFromStore || secretToUse != null) {
                            secretToUse?.wipe()
                        }
                        enteredSecret?.wipe()
                    }
                }
                if (gen != testGeneration.get()) return@launch
                testing = false
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.confirm()
                        testBanner = ConnectionTestBanner.Success(
                            if (isRu) "Подключение успешно проверено." else "Connection verified."
                        )
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        haptics.warning()
                        activeHostChallenge = result.verification
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        testBanner = ConnectionTestBanner.Error(
                            localizedRemoteErrorMessage(result.code, isRu)
                        )
                    }
                }
            } finally {
                if (gen == testGeneration.get()) {
                    testing = false
                    testJob = null
                }
            }
        }.also { job ->
            job.invokeOnCompletion {
                enteredSecret?.wipe()
            }
        }
    }

    val isBusy = testing || saving || pinningHostKey
    val ftpNeedsConsent = protocol == RemoteProtocol.FTP && !allowPlaintextFtp
    val authChoices = remember(protocol) {
        when (protocol) {
            RemoteProtocol.SFTP -> listOf(RemoteAuthMode.PASSWORD, RemoteAuthMode.SSH_KEY)
            RemoteProtocol.WEBDAV -> listOf(
                RemoteAuthMode.PASSWORD,
                RemoteAuthMode.BEARER_TOKEN,
                RemoteAuthMode.GUEST
            )
            RemoteProtocol.SMB -> listOf(RemoteAuthMode.PASSWORD, RemoteAuthMode.GUEST)
            RemoteProtocol.FTPS_EXPLICIT,
            RemoteProtocol.FTPS_IMPLICIT,
            RemoteProtocol.FTP -> listOf(RemoteAuthMode.PASSWORD, RemoteAuthMode.GUEST)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (testing) {
                cancelConnectionTest()
            }
            clearSecrets()
            validationError = null
            testBanner = null
            onDismiss()
        },
        sheetState = sheetState
    ) {
        PharosPrivacyShield(enabled = true)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.md)
                .padding(bottom = PharosSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                Text(
                    text = if (existingProfile == null) {
                        if (isRu) "Новое подключение" else "New connection"
                    } else {
                        if (isRu) "Редактировать подключение" else "Edit connection"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TransportSecurityBadge(
                    protocol = protocol,
                    requireSmbEncryption = requireSmbEncryption,
                    isRu = isRu
                )
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(MAX_LABEL_LENGTH) },
                label = { Text(if (isRu) "Название" else "Label") },
                singleLine = true,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = if (isRu) "Протокол" else "Protocol",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                RemoteProtocol.entries.forEach { entry ->
                    FilterChip(
                        selected = protocol == entry,
                        onClick = {
                            if (protocol == entry) return@FilterChip
                            haptics.tick()
                            val previousDefault = protocol.defaultPort.toString()
                            if (portText.isBlank() || portText == previousDefault) {
                                portText = entry.defaultPort.toString()
                            }
                            protocol = entry
                            if (entry != RemoteProtocol.FTP) {
                                allowPlaintextFtp = false
                            }
                            if (entry != RemoteProtocol.SFTP && authMode == RemoteAuthMode.SSH_KEY) {
                                authMode = RemoteAuthMode.PASSWORD
                            }
                            if (entry != RemoteProtocol.WEBDAV && authMode == RemoteAuthMode.BEARER_TOKEN) {
                                authMode = RemoteAuthMode.PASSWORD
                            }
                            if (entry == RemoteProtocol.SFTP && authMode == RemoteAuthMode.GUEST) {
                                authMode = RemoteAuthMode.PASSWORD
                            }
                            clearUnusedSecrets(authMode)
                            secretVisible = false
                            testBanner = null
                            validationError = null
                        },
                        enabled = !isBusy,
                        label = {
                            Text(
                                text = protocolDisplayName(entry, isRu),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    )
                }
            }

            if (protocol == RemoteProtocol.FTP) {
                PlaintextFtpWarningBanner(isRu = isRu)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .toggleable(
                            value = allowPlaintextFtp,
                            enabled = !isBusy,
                            role = Role.Checkbox,
                            onValueChange = {
                                haptics.tick()
                                allowPlaintextFtp = it
                            }
                        )
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = allowPlaintextFtp,
                        onCheckedChange = null,
                        enabled = !isBusy
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = if (isRu) {
                            "Я понимаю, что пароли и файлы передаются без шифрования (разрешить FTP)"
                        } else {
                            "I understand passwords and files travel unencrypted (allow plaintext FTP)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it.take(MAX_HOST_LENGTH) },
                    label = { Text(if (isRu) "Адрес сервера" else "Server address") },
                    placeholder = { Text("files.example.org") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        autoCorrectEnabled = false
                    ),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { input ->
                        portText = input.filter { it.isDigit() }.take(5)
                    },
                    label = { Text(if (isRu) "Порт" else "Port") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(104.dp)
                )
            }

            OutlinedTextField(
                value = basePath,
                onValueChange = { basePath = it.take(MAX_PATH_LENGTH) },
                label = { Text(if (isRu) "Начальная папка" else "Starting folder") },
                placeholder = { Text("/") },
                singleLine = true,
                enabled = !isBusy,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false
                ),
                modifier = Modifier.fillMaxWidth()
            )

            if (protocol == RemoteProtocol.SMB) {
                OutlinedTextField(
                    value = shareName,
                    onValueChange = { shareName = it.take(MAX_SHARE_NAME_LENGTH) },
                    label = { Text(if (isRu) "Имя общей папки" else "Shared folder name") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = domain,
                    onValueChange = { domain = it.take(MAX_DOMAIN_LENGTH) },
                    label = { Text(if (isRu) "Домен (необязательно)" else "Domain (optional)") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .toggleable(
                            value = requireSmbEncryption,
                            enabled = !isBusy,
                            role = Role.Switch,
                            onValueChange = {
                                haptics.tick()
                                requireSmbEncryption = it
                            }
                        )
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isRu) "Требовать шифрование SMB" else "Require SMB encryption",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Switch(
                        checked = requireSmbEncryption,
                        onCheckedChange = null,
                        enabled = !isBusy
                    )
                }
                if (!requireSmbEncryption) {
                    SmbSigningOnlyNoticeBanner(isRu = isRu)
                }
            }

            HorizontalDivider(color = PharosTheme.colors.hairline)

            Text(
                text = if (isRu) "Способ входа" else "Sign-in method",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                authChoices.forEach { mode ->
                    FilterChip(
                        selected = authMode == mode,
                        onClick = {
                            haptics.tick()
                            authMode = mode
                            clearUnusedSecrets(mode)
                            secretVisible = false
                            validationError = null
                        },
                        enabled = !isBusy,
                        label = {
                            Text(
                                text = authModeLabel(mode, isRu),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    )
                }
            }

            if (authMode != RemoteAuthMode.GUEST) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(MAX_USERNAME_LENGTH) },
                    label = { Text(if (isRu) "Имя пользователя" else "Username") },
                    singleLine = true,
                    enabled = !isBusy,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            when (authMode) {
                RemoteAuthMode.PASSWORD -> {
                    val hasStoredPassword = existingProfile != null &&
                        existingProfile.authMode == RemoteAuthMode.PASSWORD
                    SecretTextField(
                        value = passwordBuf,
                        onValueChange = { next ->
                            Arrays.fill(passwordBuf, '\u0000')
                            passwordBuf = next
                        },
                        label = if (isRu) "Пароль" else "Password",
                        placeholder = if (hasStoredPassword) {
                            if (isRu) "Без изменений" else "Unchanged"
                        } else {
                            null
                        },
                        helperText = if (hasStoredPassword) {
                            if (isRu) {
                                "Пароль уже сохранён на устройстве. Оставьте поле пустым, чтобы не менять его."
                            } else {
                                "Password is already saved on this device. Leave blank to keep it."
                            }
                        } else {
                            null
                        },
                        visible = secretVisible,
                        onToggleVisible = { secretVisible = !secretVisible },
                        enabled = !isBusy,
                        isRu = isRu
                    )
                }

                RemoteAuthMode.BEARER_TOKEN -> {
                    val hasStoredToken = existingProfile != null &&
                        existingProfile.authMode == RemoteAuthMode.BEARER_TOKEN
                    SecretTextField(
                        value = tokenBuf,
                        onValueChange = { next ->
                            Arrays.fill(tokenBuf, '\u0000')
                            tokenBuf = next
                        },
                        label = if (isRu) "Токен доступа (Bearer)" else "Access token (Bearer)",
                        placeholder = if (hasStoredToken) {
                            if (isRu) "Без изменений" else "Unchanged"
                        } else {
                            null
                        },
                        helperText = if (hasStoredToken) {
                            if (isRu) {
                                "Токен уже сохранён на устройстве. Оставьте поле пустым, чтобы не менять его."
                            } else {
                                "Token is already saved on this device. Leave blank to keep it."
                            }
                        } else {
                            null
                        },
                        visible = secretVisible,
                        onToggleVisible = { secretVisible = !secretVisible },
                        enabled = !isBusy,
                        isRu = isRu
                    )
                }

                RemoteAuthMode.SSH_KEY -> {
                    val selectedKey = remember(availableKeys, selectedSshKeyId) {
                        availableKeys.firstOrNull { it.id == selectedSshKeyId }
                    }
                    val selectedKeyLabel = remember(selectedKey) {
                        selectedKey?.let { "${it.label} (${it.algorithm})" }.orEmpty()
                    }
                    if (availableKeys.isEmpty()) {
                        Text(
                            text = if (isRu) {
                                "Нет сохранённых SSH-ключей. Создайте или импортируйте ключ в разделе «SSH-ключи»."
                            } else {
                                "No saved SSH keys. Generate or import one from SSH Keys first."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = PharosTheme.colors.danger
                        )
                    } else {
                        ExposedDropdownMenuBox(
                            expanded = keyDropdownExpanded,
                            onExpandedChange = { if (!isBusy) keyDropdownExpanded = it }
                        ) {
                            OutlinedTextField(
                                value = selectedKeyLabel,
                                onValueChange = {},
                                readOnly = true,
                                enabled = !isBusy,
                                label = { Text(if (isRu) "SSH-ключ" else "SSH key") },
                                trailingIcon = {
                                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = keyDropdownExpanded)
                                },
                                modifier = Modifier
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(
                                expanded = keyDropdownExpanded,
                                onDismissRequest = { keyDropdownExpanded = false }
                            ) {
                                availableKeys.forEach { key ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "${key.label} (${key.algorithm})",
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        onClick = {
                                            selectedSshKeyId = key.id
                                            keyDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    val editingSshKey = existingProfile != null &&
                        existingProfile.authMode == RemoteAuthMode.SSH_KEY
                    SecretTextField(
                        value = passphraseBuf,
                        onValueChange = { next ->
                            Arrays.fill(passphraseBuf, '\u0000')
                            passphraseBuf = next
                        },
                        label = if (isRu) "Парольная фраза ключа" else "Key passphrase",
                        placeholder = if (editingSshKey) {
                            if (isRu) "Без изменений" else "Unchanged"
                        } else {
                            if (isRu) "Необязательно" else "Optional"
                        },
                        helperText = if (editingSshKey) {
                            if (isRu) {
                                "Оставьте поле пустым, чтобы сохранить текущую фразу."
                            } else {
                                "Leave blank to keep the saved passphrase, if set."
                            }
                        } else {
                            null
                        },
                        visible = secretVisible,
                        onToggleVisible = { secretVisible = !secretVisible },
                        enabled = !isBusy,
                        isRu = isRu
                    )
                }

                RemoteAuthMode.GUEST -> Unit
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = PharosSpacing.xxs),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(NoteIconSize)
                )
                Text(
                    text = if (isRu) {
                        "Пароли и закрытые SSH-ключи хранятся в зашифрованном хранилище устройства и не попадают в резервные копии, экспорт и журналы."
                    } else {
                        "Passwords and SSH private keys are encrypted in this device's secure storage and excluded from backups, exports, and logs."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }

            if (validationError != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.danger.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.padding(PharosSpacing.sm)
                    )
                }
            }

            val banner = testBanner
            if (banner != null) {
                val color = when (banner) {
                    is ConnectionTestBanner.Success -> PharosTheme.colors.success
                    is ConnectionTestBanner.Error -> PharosTheme.colors.danger
                }
                val icon = when (banner) {
                    is ConnectionTestBanner.Success -> Icons.Rounded.CheckCircle
                    is ConnectionTestBanner.Error -> Icons.Rounded.ErrorOutline
                }
                val text = when (banner) {
                    is ConnectionTestBanner.Success -> banner.text
                    is ConnectionTestBanner.Error -> banner.text
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = color.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(PharosSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(StatusIconSize)
                        )
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = color,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xxs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedButton(
                    onClick = {
                        if (isBusy || ftpNeedsConsent) return@OutlinedButton
                        buildCandidateProfile()
                            .onSuccess { candidate -> runConnectionTest(candidate) }
                            .onFailure { err ->
                                haptics.warning()
                                validationError = sanitizeUiErrorText(
                                    err.message,
                                    if (isRu) "Проверьте поля подключения." else "Check connection fields."
                                )
                            }
                    },
                    enabled = !isBusy && !ftpNeedsConsent,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                ) {
                    if (testing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(ProgressSize),
                            strokeWidth = ProgressStroke
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    }
                    Text(
                        text = if (isRu) "Проверить" else "Test connection",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = {
                        if (isBusy || ftpNeedsConsent) return@Button
                        buildCandidateProfile()
                            .onSuccess { candidate ->
                                saving = true
                                validationError = null
                                val secretCopy = buildSecretCopyOrNull()
                                val shouldClearStoredSecret = existingProfile != null &&
                                    secretCopy == null &&
                                    (!credentialsContextMatches(existingProfile, candidate) ||
                                        candidate.authMode == RemoteAuthMode.GUEST)
                                scope.launch {
                                    val saveResult = try {
                                        withContext(Dispatchers.IO) {
                                            try {
                                                connectionStore.saveProfile(
                                                    profile = candidate,
                                                    secret = secretCopy,
                                                    clearStoredSecret = shouldClearStoredSecret
                                                )
                                            } finally {
                                                secretCopy?.wipe()
                                            }
                                        }
                                    } finally {
                                        saving = false
                                    }
                                    when (saveResult) {
                                        is RemoteSaveResult.Success -> {
                                            clearSecrets()
                                            haptics.confirm()
                                            onStatusMessage(
                                                if (isRu) "Подключение сохранено" else "Connection saved"
                                            )
                                            onSaved(saveResult.profile)
                                        }

                                        is RemoteSaveResult.KeyInvalidated -> {
                                            haptics.warning()
                                            validationError = if (isRu) {
                                                "Системный ключ шифрования обновился. Введите данные для входа ещё раз."
                                            } else {
                                                "Device encryption key was reset. Please re-enter your login details."
                                            }
                                        }

                                        is RemoteSaveResult.Error -> {
                                            haptics.warning()
                                            validationError = if (isRu) {
                                                "Не удалось сохранить подключение."
                                            } else {
                                                "Could not save connection."
                                            }
                                        }
                                    }
                                }.invokeOnCompletion {
                                    secretCopy?.wipe()
                                }
                            }
                            .onFailure { err ->
                                haptics.warning()
                                validationError = sanitizeUiErrorText(
                                    err.message,
                                    if (isRu) "Проверьте поля подключения." else "Check connection fields."
                                )
                            }
                    },
                    enabled = !isBusy && !ftpNeedsConsent,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(ProgressSize),
                            strokeWidth = ProgressStroke,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    }
                    Text(
                        text = if (isRu) "Сохранить" else "Save",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            TextButton(
                onClick = {
                    if (testing && !saving) {
                        haptics.tick()
                        cancelConnectionTest()
                    } else {
                        clearSecrets()
                        validationError = null
                        testBanner = null
                        onDismiss()
                    }
                },
                enabled = (testing && !saving) || !isBusy,
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
            ) {
                Text(
                    text = if (testing && !saving) {
                        if (isRu) "Отменить проверку" else "Cancel test"
                    } else {
                        if (isRu) "Отмена" else "Cancel"
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val challenge = activeHostChallenge
    if (challenge != null) {
        TofuPromptDialog(
            verification = challenge,
            onTrustUnknown = { unknown ->
                if (pinningHostKey || isBusy) return@TofuPromptDialog
                pinningHostKey = true
                activeHostChallenge = null
                scope.launch {
                    val pinResult = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                tofuStore.pin(
                                    host = unknown.host,
                                    port = unknown.port,
                                    algorithm = unknown.algorithm,
                                    fingerprintSha256 = unknown.fingerprintSha256
                                )
                            }
                        }
                    } finally {
                        pinningHostKey = false
                    }
                    pinResult.onSuccess {
                        buildCandidateProfile().onSuccess { runConnectionTest(it) }
                    }.onFailure {
                        testBanner = ConnectionTestBanner.Error(
                            if (isRu) "Не удалось сохранить ключ сервера." else "Could not save server key."
                        )
                    }
                }
            },
            onReplaceMismatch = { mismatch ->
                if (pinningHostKey || isBusy) return@TofuPromptDialog
                pinningHostKey = true
                activeHostChallenge = null
                scope.launch {
                    val replaceResult = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                tofuStore.replacePin(
                                    host = mismatch.host,
                                    port = mismatch.port,
                                    algorithm = mismatch.algorithm,
                                    newFingerprintSha256 = mismatch.actualFingerprint
                                )
                            }
                        }
                    } finally {
                        pinningHostKey = false
                    }
                    replaceResult.onSuccess {
                        buildCandidateProfile().onSuccess { runConnectionTest(it) }
                    }.onFailure {
                        testBanner = ConnectionTestBanner.Error(
                            if (isRu) "Не удалось обновить ключ сервера." else "Could not update server key."
                        )
                    }
                }
            },
            onCancel = {
                activeHostChallenge = null
            }
        )
    }
}

@Composable
private fun SecretTextField(
    value: CharArray,
    onValueChange: (CharArray) -> Unit,
    label: String,
    placeholder: String?,
    helperText: String?,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    enabled: Boolean,
    isRu: Boolean
) {
    OutlinedTextField(
        value = String(value),
        onValueChange = { next -> onValueChange(next.toCharArray()) },
        label = { Text(label) },
        placeholder = if (placeholder != null) {
            {
                Text(
                    text = placeholder,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            null
        },
        supportingText = if (helperText != null) {
            { Text(helperText) }
        } else {
            null
        },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (visible) {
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
                onClick = onToggleVisible,
                enabled = enabled,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (visible) {
                        if (isRu) "Скрыть" else "Hide"
                    } else {
                        if (isRu) "Показать" else "Show"
                    }
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

private fun authModeLabel(mode: RemoteAuthMode, isRu: Boolean): String = when (mode) {
    RemoteAuthMode.PASSWORD -> if (isRu) "Пароль" else "Password"
    RemoteAuthMode.SSH_KEY -> if (isRu) "SSH-ключ" else "SSH key"
    RemoteAuthMode.BEARER_TOKEN -> if (isRu) "Токен" else "Token"
    RemoteAuthMode.GUEST -> if (isRu) "Гость" else "Guest"
}
