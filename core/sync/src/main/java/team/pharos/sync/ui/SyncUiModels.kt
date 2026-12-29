package team.pharos.sync.ui

import androidx.compose.runtime.Immutable
import java.io.Closeable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState
import team.pharos.sync.SyncStatus
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.network.redactSensitiveUrlAndText
import team.pharos.sync.providers.WebDavConfig
import team.pharos.sync.providers.WebDavPreset

@Immutable
data class SyncProviderOption(
    val type: SyncProviderType,
    val title: String,
    val subtitle: String? = null,
    val connected: Boolean = false
)

@Immutable
data class SyncSetupUiState(
    val status: SyncStatus = SyncStatus(
        provider = SyncProviderType.SYSTEM_LOCAL,
        state = SyncState.UNCONFIGURED
    ),
    val enabled: Boolean = false,
    val activeProvider: SyncProviderType? = null,
    val connectedAccountLabel: String? = null,
    val remoteEndpoint: String? = null,
    val lastSnapshotHash: String? = null,
    val passphraseConfigured: Boolean = false,
    val autoSyncWifiOnly: Boolean = true,
    val autoSyncChargingOnly: Boolean = false,
    val conflictCount: Int = 0,
    val isBusy: Boolean = false,
    val inlineError: String? = null
) {
    val isConfigured: Boolean
        get() = activeProvider != null &&
            activeProvider != SyncProviderType.SYSTEM_LOCAL &&
            status.state != SyncState.UNCONFIGURED

    val isSyncingNow: Boolean
        get() = isBusy || status.state == SyncState.SYNCING

    val shortSnapshotHash: String?
        get() = formatShortHash(lastSnapshotHash)
}

@Immutable
data class WebDavConfigDraft(
    val presetId: String = WEBDAV_PRESET_CUSTOM,
    val serverUrl: String = "",
    val folderPath: String = WebDavPreset.CUSTOM.defaultFolder,
    val username: String = "",
    val password: String = "",
    val allowInsecureLocalLan: Boolean = false
) {
    val preset: WebDavPreset
        get() = WebDavPreset.fromId(presetId)

    fun withoutPassword(): WebDavConfigDraft =
        if (password.isEmpty()) this else copy(password = "")

    fun toWebDavConfig(passwordChars: CharArray = password.toCharArray()): WebDavConfig =
        WebDavConfig(
            baseUrl = serverUrl.trim(),
            folderPath = folderPath.trim().trim('/').ifEmpty { WebDavPreset.DEFAULT_SUGGESTED_FOLDER },
            username = username.trim(),
            password = passwordChars,
            allowInsecureLocalLan = allowInsecureLocalLan
        )

    override fun toString(): String =
        "WebDavConfigDraft(" +
            "presetId=$presetId, " +
            "serverUrl=${redactSensitiveUrlAndText(serverUrl)}, " +
            "folderPath=$folderPath, " +
            "username=${if (username.isBlank()) "" else "<redacted>"}, " +
            "password=${if (password.isBlank()) "" else "<redacted>"}, " +
            "allowInsecureLocalLan=$allowInsecureLocalLan" +
            ")"
}

/**
 * Wipeable character buffer for WebDAV password entry in the setup dialog.
 *
 * Overwrites previous backing arrays on update and zeroes active characters
 * when [clear] or [close] is called.
 */
internal class WebDavPasswordBuffer(initial: String = "") : Closeable {
    private var chars: CharArray = initial.toCharArray()
    private var version: Int = 0

    val length: Int
        get() = chars.size

    val isEmpty: Boolean
        get() = chars.isEmpty()

    fun update(next: String): Int {
        chars.fill('\u0000')
        chars = next.toCharArray()
        version++
        return version
    }

    fun copyChars(): CharArray = chars.copyOf()

    fun snapshotForField(): String = if (chars.isEmpty()) "" else String(chars)

    fun clear(): Int {
        chars.fill('\u0000')
        chars = CharArray(0)
        version++
        return version
    }

    internal fun isCleared(): Boolean = chars.isEmpty() || chars.all { it == '\u0000' }

    override fun close() {
        clear()
    }

    override fun toString(): String = "WebDavPasswordBuffer(length=${chars.size})"
}

@Immutable
sealed interface WebDavTestState {
    data object Idle : WebDavTestState
    data object Testing : WebDavTestState
    data class Success(val message: String? = null) : WebDavTestState
    data class Error(val message: String) : WebDavTestState
}

@Immutable
data class SyncStrings(
    val isRussian: Boolean,
    val screenTitle: String,
    val backContentDescription: String,
    val closeContentDescription: String,
    val statusSectionTitle: String,
    val statusDisabled: String,
    val statusIdle: String,
    val statusSyncing: String,
    val statusSynced: String,
    val statusOffline: String,
    val statusError: String,
    val statusLastSyncPrefix: String,
    val statusNotSyncedYet: String,
    val statusSnapshotLabel: String,
    val statusPendingChangesLabel: String,
    val actionSyncNow: String,
    val actionDisconnect: String,
    val disconnectConfirmTitle: String,
    val disconnectConfirmBody: String,
    val actionCancel: String,
    val providersSectionTitle: String,
    val providerGoogleDrive: String,
    val providerGoogleDriveSubtitle: String,
    val providerYandexDisk: String,
    val providerYandexDiskSubtitle: String,
    val providerWebDav: String,
    val providerWebDavSubtitle: String,
    val providerProtonDrive: String,
    val providerProtonDriveCaption: String,
    val providerConnectedBadge: String,
    val encryptionSectionTitle: String,
    val passphraseTitle: String,
    val passphraseConfiguredSubtitle: String,
    val passphraseMissingSubtitle: String,
    val wifiOnlyTitle: String,
    val wifiOnlySubtitle: String,
    val chargingOnlyTitle: String,
    val chargingOnlySubtitle: String,
    val reviewSectionTitle: String,
    val conflictsTitle: String,
    val conflictsSubtitleNone: String,
    val auditLogTitle: String,
    val auditLogSubtitle: String,
    val webDavTitle: String,
    val webDavPresetsLabel: String,
    val webDavCustomPreset: String,
    val webDavUrlLabel: String,
    val webDavUrlPlaceholder: String,
    val webDavFolderLabel: String,
    val webDavFolderPlaceholder: String,
    val webDavUsernameLabel: String,
    val webDavPasswordLabel: String,
    val webDavShowPassword: String,
    val webDavHidePassword: String,
    val webDavAllowLanHttp: String,
    val webDavAllowLanHttpSubtitle: String,
    val webDavInvalidUrlError: String,
    val webDavInsecureHttpError: String,
    val webDavTestingLabel: String,
    val webDavTestSuccessDefault: String,
    val webDavTestButton: String,
    val webDavSaveButton: String,
    val conflictsSheetTitle: String,
    val conflictsEmptyTitle: String,
    val conflictsEmptyDescription: String,
    val conflictLocalLabel: String,
    val conflictRemoteLabel: String,
    val conflictDeletedValue: String,
    val conflictEmptyValue: String,
    val conflictKeepLocal: String,
    val conflictKeepRemote: String,
    val conflictCustomValue: String,
    val conflictCustomFieldLabel: String,
    val conflictApplyCustom: String,
    val auditScreenTitle: String,
    val auditPrivacyNote: String,
    val auditClearAction: String,
    val auditClearConfirmTitle: String,
    val auditClearConfirmBody: String,
    val auditEmptyTitle: String,
    val auditEmptyDescription: String,
    val auditBlockedBadge: String,
    val auditDurationSuffix: String,
    val auditRequestPrefix: String,
    val auditResponsePrefix: String
) {
    fun providerTitle(type: SyncProviderType): String = when (type) {
        SyncProviderType.GOOGLE_DRIVE -> providerGoogleDrive
        SyncProviderType.YANDEX_DISK -> providerYandexDisk
        SyncProviderType.WEBDAV -> providerWebDav
        SyncProviderType.PROTON_DRIVE_BRIDGE -> providerProtonDrive
        SyncProviderType.SYSTEM_LOCAL -> statusDisabled
    }

    fun conflictsCountSubtitle(count: Int): String {
        if (count <= 0) return conflictsSubtitleNone
        return if (isRussian) {
            "Требуют выбора: $count"
        } else {
            "Needs review: $count"
        }
    }

    fun auditSubtitle(total: Int, blocked: Int): String {
        if (total <= 0) return ""
        return if (isRussian) {
            val base = "$total запис."
            if (blocked > 0) "$base · заблокировано: $blocked" else base
        } else {
            val base = if (total == 1) "1 entry" else "$total entries"
            if (blocked > 0) "$base · blocked: $blocked" else base
        }
    }

    fun webDavPresets(): List<WebDavPreset> = WebDavPreset.entries

    fun webDavPresetLabel(preset: WebDavPreset): String = when (preset) {
        WebDavPreset.NEXTCLOUD -> "Nextcloud"
        WebDavPreset.OWNCLOUD -> "ownCloud"
        WebDavPreset.YANDEX_WEBDAV -> if (isRussian) "Яндекс Диск" else "Yandex Disk"
        WebDavPreset.KOOFR -> "Koofr"
        WebDavPreset.HETZNER -> "Hetzner"
        WebDavPreset.CUSTOM -> webDavCustomPreset
    }

    fun fieldDisplayName(rawFieldName: String): String {
        val key = rawFieldName.trim().lowercase(Locale.ROOT)
        return if (isRussian) {
            when (key) {
                "name", "displayname", "display_name", "fullname", "full_name" -> "Имя"
                "firstname", "first_name", "givenname" -> "Имя"
                "lastname", "last_name", "familyname" -> "Фамилия"
                "phone", "phones", "phonenumber", "phone_number" -> "Телефон"
                "email", "emails", "mail" -> "Эл. почта"
                "note", "notes", "comment" -> "Заметка"
                "organization", "org", "company" -> "Организация"
                "title", "jobtitle", "job_title", "role" -> "Должность"
                "address", "addresses" -> "Адрес"
                "birthday", "birth_date" -> "День рождения"
                "website", "url" -> "Сайт"
                "tags", "labels", "groups" -> "Теги"
                "favorite", "starred" -> "Избранное"
                else -> rawFieldName.replace('_', ' ').replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
                }
            }
        } else {
            when (key) {
                "name", "displayname", "display_name", "fullname", "full_name" -> "Name"
                "firstname", "first_name", "givenname" -> "First name"
                "lastname", "last_name", "familyname" -> "Last name"
                "phone", "phones", "phonenumber", "phone_number" -> "Phone"
                "email", "emails", "mail" -> "Email"
                "note", "notes", "comment" -> "Note"
                "organization", "org", "company" -> "Organization"
                "title", "jobtitle", "job_title", "role" -> "Job title"
                "address", "addresses" -> "Address"
                "birthday", "birth_date" -> "Birthday"
                "website", "url" -> "Website"
                "tags", "labels", "groups" -> "Tags"
                "favorite", "starred" -> "Favorite"
                else -> rawFieldName.replace('_', ' ').replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
                }
            }
        }
    }

    companion object {
        private val RussianStrings: SyncStrings = SyncStrings(
            isRussian = true,
            screenTitle = "Синхронизация",
            backContentDescription = "Назад",
            closeContentDescription = "Закрыть",
            statusSectionTitle = "Статус",
            statusDisabled = "Отключена",
            statusIdle = "Готово к синхронизации",
            statusSyncing = "Синхронизация",
            statusSynced = "Синхронизировано",
            statusOffline = "Нет сети",
            statusError = "Ошибка синхронизации",
            statusLastSyncPrefix = "Последний обмен:",
            statusNotSyncedYet = "Обменов ещё не было",
            statusSnapshotLabel = "Снимок",
            statusPendingChangesLabel = "Ожидают отправки",
            actionSyncNow = "Синхронизировать сейчас",
            actionDisconnect = "Отключить",
            disconnectConfirmTitle = "Отключить синхронизацию?",
            disconnectConfirmBody = "Локальные данные останутся на устройстве. Данные в облаке не будут удалены.",
            actionCancel = "Отмена",
            providersSectionTitle = "Хранилище",
            providerGoogleDrive = "Google Диск",
            providerGoogleDriveSubtitle = "Зашифрованная копия в закрытой папке приложения",
            providerYandexDisk = "Яндекс Диск",
            providerYandexDiskSubtitle = "Зашифрованная копия в папке приложения",
            providerWebDav = "WebDAV / Nextcloud",
            providerWebDavSubtitle = "Свой сервер, NAS или совместимое облако",
            providerProtonDrive = "Proton Drive (папка)",
            providerProtonDriveCaption = "Использует выбранную папку в официальном приложении Proton Drive. Данные шифруются до сохранения.",
            providerConnectedBadge = "Подключено",
            encryptionSectionTitle = "Шифрование и условия",
            passphraseTitle = "Парольная фраза",
            passphraseConfiguredSubtitle = "Задана для шифрования резервных копий",
            passphraseMissingSubtitle = "Не задана — требуется перед первым обменом",
            wifiOnlyTitle = "Только по Wi-Fi",
            wifiOnlySubtitle = "Не использовать мобильный трафик в фоне",
            chargingOnlyTitle = "Только на зарядке",
            chargingOnlySubtitle = "Запускать фоновый обмен при подключении питания",
            reviewSectionTitle = "Проверка",
            conflictsTitle = "Конфликты",
            conflictsSubtitleNone = "Расхождений нет",
            auditLogTitle = "Журнал сети",
            auditLogSubtitle = "Все исходящие запросы без токенов и содержимого",
            webDavTitle = "WebDAV / Nextcloud",
            webDavPresetsLabel = "Быстрый выбор",
            webDavCustomPreset = "Свой",
            webDavUrlLabel = "Адрес сервера",
            webDavUrlPlaceholder = WebDavPreset.OWNCLOUD.baseUrl,
            webDavFolderLabel = "Папка",
            webDavFolderPlaceholder = WebDavPreset.CUSTOM.defaultFolder,
            webDavUsernameLabel = "Имя пользователя",
            webDavPasswordLabel = "Пароль или пароль приложения",
            webDavShowPassword = "Показать пароль",
            webDavHidePassword = "Скрыть пароль",
            webDavAllowLanHttp = "Разрешить HTTP в локальной сети",
            webDavAllowLanHttpSubtitle = "Только для частных адресов: 192.168.x.x, 10.x.x.x, 172.16–31.x.x и localhost",
            webDavInvalidUrlError = "Укажите корректный адрес сервера, начиная с https://",
            webDavInsecureHttpError = "HTTP разрешён только для локальной сети при включённом переключателе",
            webDavTestingLabel = "Проверка соединения",
            webDavTestSuccessDefault = "Сервер доступен",
            webDavTestButton = "Проверить",
            webDavSaveButton = "Сохранить",
            conflictsSheetTitle = "Конфликты",
            conflictsEmptyTitle = "Конфликтов нет",
            conflictsEmptyDescription = "Все записи на устройстве и в облаке совпадают.",
            conflictLocalLabel = "Локальное",
            conflictRemoteLabel = "В облаке",
            conflictDeletedValue = "Удалено",
            conflictEmptyValue = "Пусто",
            conflictKeepLocal = "Оставить локальное",
            conflictKeepRemote = "Взять из облака",
            conflictCustomValue = "Своё значение",
            conflictCustomFieldLabel = "Итоговое значение",
            conflictApplyCustom = "Применить",
            auditScreenTitle = "Журнал сети",
            auditPrivacyNote = "Токены, пароли, заголовки авторизации и содержимое запросов не сохраняются.",
            auditClearAction = "Очистить",
            auditClearConfirmTitle = "Очистить журнал сети?",
            auditClearConfirmBody = "Записи о прошлых сетевых запросах будут удалены с устройства.",
            auditEmptyTitle = "Сетевых запросов не было",
            auditEmptyDescription = "Здесь будут отображаться все исходящие обращения синхронизации.",
            auditBlockedBadge = "Заблокировано",
            auditDurationSuffix = "мс",
            auditRequestPrefix = "↑",
            auditResponsePrefix = "↓"
        )

        private val EnglishStrings: SyncStrings = SyncStrings(
            isRussian = false,
            screenTitle = "Sync",
            backContentDescription = "Back",
            closeContentDescription = "Close",
            statusSectionTitle = "Status",
            statusDisabled = "Disabled",
            statusIdle = "Ready to sync",
            statusSyncing = "Syncing",
            statusSynced = "Synced",
            statusOffline = "Offline",
            statusError = "Sync failed",
            statusLastSyncPrefix = "Last sync:",
            statusNotSyncedYet = "No sync completed yet",
            statusSnapshotLabel = "Snapshot",
            statusPendingChangesLabel = "Pending changes",
            actionSyncNow = "Sync now",
            actionDisconnect = "Disconnect",
            disconnectConfirmTitle = "Disconnect sync?",
            disconnectConfirmBody = "Local data stays on this device. Cloud files will not be deleted.",
            actionCancel = "Cancel",
            providersSectionTitle = "Storage",
            providerGoogleDrive = "Google Drive",
            providerGoogleDriveSubtitle = "Encrypted copy in a private app folder",
            providerYandexDisk = "Yandex Disk",
            providerYandexDiskSubtitle = "Encrypted copy in the app folder",
            providerWebDav = "WebDAV / Nextcloud",
            providerWebDavSubtitle = "Your server, NAS, or compatible cloud",
            providerProtonDrive = "Proton Drive (folder)",
            providerProtonDriveCaption = "Uses the selected folder in the official Proton Drive app. Data is encrypted before saving.",
            providerConnectedBadge = "Connected",
            encryptionSectionTitle = "Encryption and schedule",
            passphraseTitle = "Passphrase",
            passphraseConfiguredSubtitle = "Set for encrypted backups",
            passphraseMissingSubtitle = "Not set — required before the first sync",
            wifiOnlyTitle = "Wi-Fi only",
            wifiOnlySubtitle = "Avoid cellular data during background sync",
            chargingOnlyTitle = "Only while charging",
            chargingOnlySubtitle = "Run background sync when plugged in",
            reviewSectionTitle = "Review",
            conflictsTitle = "Conflicts",
            conflictsSubtitleNone = "No conflicts",
            auditLogTitle = "Network log",
            auditLogSubtitle = "Outbound requests without tokens or payloads",
            webDavTitle = "WebDAV / Nextcloud",
            webDavPresetsLabel = "Quick presets",
            webDavCustomPreset = "Custom",
            webDavUrlLabel = "Server URL",
            webDavUrlPlaceholder = WebDavPreset.OWNCLOUD.baseUrl,
            webDavFolderLabel = "Folder",
            webDavFolderPlaceholder = WebDavPreset.CUSTOM.defaultFolder,
            webDavUsernameLabel = "Username",
            webDavPasswordLabel = "Password or app password",
            webDavShowPassword = "Show password",
            webDavHidePassword = "Hide password",
            webDavAllowLanHttp = "Allow HTTP on local network",
            webDavAllowLanHttpSubtitle = "Private addresses only: 192.168.x.x, 10.x.x.x, 172.16–31.x.x, and localhost",
            webDavInvalidUrlError = "Enter a valid server URL starting with https://",
            webDavInsecureHttpError = "HTTP is only allowed for local network addresses when enabled",
            webDavTestingLabel = "Testing connection",
            webDavTestSuccessDefault = "Server reachable",
            webDavTestButton = "Test",
            webDavSaveButton = "Save",
            conflictsSheetTitle = "Conflicts",
            conflictsEmptyTitle = "No conflicts",
            conflictsEmptyDescription = "Local and cloud records match.",
            conflictLocalLabel = "Local",
            conflictRemoteLabel = "Cloud",
            conflictDeletedValue = "Deleted",
            conflictEmptyValue = "Empty",
            conflictKeepLocal = "Keep local",
            conflictKeepRemote = "Use cloud",
            conflictCustomValue = "Custom value",
            conflictCustomFieldLabel = "Resolved value",
            conflictApplyCustom = "Apply",
            auditScreenTitle = "Network log",
            auditPrivacyNote = "Tokens, passwords, authorization headers, and request bodies are never logged.",
            auditClearAction = "Clear",
            auditClearConfirmTitle = "Clear network log?",
            auditClearConfirmBody = "Previous outbound request entries will be removed from this device.",
            auditEmptyTitle = "No network requests recorded",
            auditEmptyDescription = "Every outbound sync request will appear here.",
            auditBlockedBadge = "Blocked",
            auditDurationSuffix = "ms",
            auditRequestPrefix = "↑",
            auditResponsePrefix = "↓"
        )

        fun defaultFor(locale: Locale = Locale.getDefault()): SyncStrings {
            return if (locale.language.equals("ru", ignoreCase = true)) {
                RussianStrings
            } else {
                EnglishStrings
            }
        }

        fun russian(): SyncStrings = RussianStrings

        fun english(): SyncStrings = EnglishStrings
    }
}

internal const val WEBDAV_PRESET_CUSTOM = "custom"
private const val SHORT_HASH_LENGTH = 8

private val SyncTimestampFormatterRu: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("ru"))
private val SyncTimestampFormatterEn: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)
private val AuditTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
private val AuditDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd", Locale.US)

internal fun formatShortHash(hash: String?): String? {
    val cleaned = hash?.trim().orEmpty()
    if (cleaned.isEmpty()) return null
    return cleaned.take(SHORT_HASH_LENGTH)
}

internal fun formatSyncTimestamp(
    epochMillis: Long?,
    locale: Locale = Locale.getDefault()
): String? {
    if (epochMillis == null || epochMillis <= 0L) return null
    val zoned = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    val formatter = if (locale.language.equals("ru", ignoreCase = true)) {
        SyncTimestampFormatterRu
    } else {
        SyncTimestampFormatterEn
    }
    return formatter.format(zoned)
}

internal fun formatHlcTimestamp(
    hlc: String,
    locale: Locale = Locale.getDefault()
): String? {
    val parsed = HlcTimestamp.parse(hlc) ?: return null
    return formatSyncTimestamp(parsed.physicalMillis, locale)
}

internal fun formatAuditTimestamp(epochMillis: Long): String {
    if (epochMillis <= 0L) return "—"
    val zoned = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    return "${AuditDateFormatter.format(zoned)} ${AuditTimeFormatter.format(zoned)}"
}

internal fun formatByteCount(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "${safe}B"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", safe / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", safe / (1024.0 * 1024.0))
    }
}
