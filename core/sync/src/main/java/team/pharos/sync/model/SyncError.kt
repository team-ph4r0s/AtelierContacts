package team.pharos.sync.model

import java.util.Locale

/**
 * Structured, user-safe error codes for cloud and folder synchronization.
 *
 * Storage adapters and the sync engine map low-level failures to these codes and
 * format them through [SyncErrorFormatter] so raw protocol details, HTTP status
 * codes, tokens, URLs, and local filesystem paths never reach end users.
 */
enum class SyncErrorCode {
    NOT_SIGNED_IN,
    CLOUD_NOT_CONFIGURED,
    TOKEN_EXPIRED,
    OFFLINE_OR_NETWORK,
    RATE_LIMITED,
    FOLDER_UNAVAILABLE,
    PERMISSION_REVOKED,
    WRONG_PASSPHRASE,
    PASSPHRASE_MISSING,
    CORRUPT_SNAPSHOT,
    OVERSIZED_SNAPSHOT,
    APP_MISMATCH,
    CONFLICT,
    QUOTA_EXCEEDED,
    UPLOAD_FAILED,
    SYNC_DISABLED,
    HOST_BLOCKED,
    OFFLINE_EDITION,
    CANCELLED,
    UNKNOWN
}

/**
 * Typed user-facing sync error pairing a [SyncErrorCode] with an optional
 * non-sensitive internal detail tag.
 *
 * [toString] intentionally omits [detail] so diagnostic tags cannot accidentally
 * leak into logs or crash reports.
 */
data class SyncUserError(
    val code: SyncErrorCode,
    val detail: String? = null
) {
    override fun toString(): String = "SyncUserError(code=$code)"
}

/**
 * Pure-JVM formatter and normalizer for user-facing sync errors and status notices.
 *
 * Produces warm, natural RU/EN sentence-case copy without raw developer jargon,
 * protocol acronyms, stack traces, secrets, query URLs, or local filesystem paths.
 */
object SyncErrorFormatter {

    private const val MAX_USER_MESSAGE_LENGTH = 240

    private val LEGACY_VAULT_SAVED_RU =
        Regex("""Резервная копия сохранена \(объектов: (\d+)\)""")
    private val LEGACY_VAULT_SAVED_EN =
        Regex("""(?:Encrypted backup|Backup) (?:saved|exported) \((\d+) items\)""")
    private val LEGACY_VAULT_RESTORED_RU =
        Regex("""Восстановлено объектов: (\d+)""")
    private val LEGACY_VAULT_RESTORED_EN =
        Regex("""(?:Backup restored|Restored) \(?(\d+) items\)?""")
    private val LEGACY_SYNC_CONFLICTS_RU =
        Regex("""Синхронизация завершена \(объектов: (\d+), конфликтов: (\d+)\)""")
    private val LEGACY_SYNC_CONFLICTS_EN =
        Regex("""Sync completed \((\d+) items, (\d+) conflicts\)""")
    private val LEGACY_SYNC_OK_RU =
        Regex("""Синхронизация завершена \(объектов: (\d+)\)""")
    private val LEGACY_SYNC_OK_EN =
        Regex("""Sync completed \((\d+) items\)""")

    private val HTTP_STATUS_REGEX =
        Regex("""\bHTTP\s+(\d{3})\b""", RegexOption.IGNORE_CASE)
    private val HTTP_WILDCARD_REGEX =
        Regex("""\bHTTP\s+[1-5](?:\d\d|xx)\b""", RegexOption.IGNORE_CASE)
    private val STACK_FRAME_REGEX =
        Regex("""(?:\bat\s+[A-Za-z0-9_$.]+\([^)]*\)|\bstack\s*trace\b)""", RegexOption.IGNORE_CASE)
    private val EXCEPTION_CLASS_REGEX =
        Regex("""\b(?:[A-Za-z0-9_$.]*(?:Exception|Throwable)|[A-Z][A-Za-z0-9_$.]*[a-z][A-Za-z0-9_$.]*Error|java\.[a-z0-9_.]+|android\.[a-z0-9_.]+)\b""")
    private val SENSITIVE_OR_URL_REGEX = Regex(
        """(?i)(?:[a-z][a-z0-9+.-]*://|(?<![A-Za-z0-9+.-]:/)\b[^\s/:?#]+:[^\s/?#]+@[A-Za-z0-9\[.]|\b(?:bearer|basic)(?:\s+|%20)\S+|\boauth(?:\s+|%20)(?=[A-Za-z0-9._~+/=-]*[0-9_+/=-])[A-Za-z0-9._~+/=-]{6,}|\b(?:access_token|refresh_token|id_token|client_secret|code_verifier|password|passwd|pwd|passphrase|private_key|api_key|apikey|authorization|set-cookie|cookie|token|secret|signature|sig|session|sessionid|sid|csrf)\s*[:=])"""
    )
    private val LOCAL_PATH_REGEX = Regex(
        """(?i)(?:/(?:data|storage|sdcard|proc|etc|mnt|system)/|(?:^|\s)[A-Z]:\\)"""
    )
    private val INTERNAL_FORMAT_REGEX = Regex(
        """\b(?:PHAR02|PHCLK\d*|PHRK01|ATEL01|SQLite|RoomDatabase|NullPointer|IllegalState|IllegalArgument)\b""",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_JARGON_REGEX = Regex(
        """\b(SAF|OAuth|E2EE|PBKDF2|AES-256-GCM|AES|GCM|WebDAV|HLC|SHA-256|KDF|UTF-8|provider)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SNAPSHOT_WORD_EN_REGEX = Regex("""\bsnapshot\b""", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex(""" {2,}""")

    private val CLOUD_ONLY_CODES = setOf(
        SyncErrorCode.NOT_SIGNED_IN,
        SyncErrorCode.CLOUD_NOT_CONFIGURED,
        SyncErrorCode.TOKEN_EXPIRED,
        SyncErrorCode.OFFLINE_EDITION
    )

    /**
     * Formats [code] into a natural human RU or EN sentence-case message.
     */
    fun format(
        code: SyncErrorCode,
        locale: Locale = Locale.getDefault(),
        isOfflineFlavor: Boolean = false
    ): String {
        val effectiveCode = if (isOfflineFlavor && code in CLOUD_ONLY_CODES) {
            SyncErrorCode.OFFLINE_EDITION
        } else {
            code
        }
        val isRu = isRussianLocale(locale)
        return when (effectiveCode) {
            SyncErrorCode.NOT_SIGNED_IN -> if (isRu) {
                "Войдите в облачный аккаунт, чтобы включить синхронизацию."
            } else {
                "Sign in to your cloud account to start syncing."
            }

            SyncErrorCode.CLOUD_NOT_CONFIGURED -> if (isRu) {
                "Вход в этот облачный сервис пока недоступен. Выберите локальную папку или сохраните резервную копию .phvault."
            } else {
                "Sign-in for this cloud service is not available yet. Choose a local folder or save a .phvault backup."
            }

            SyncErrorCode.TOKEN_EXPIRED -> if (isRu) {
                "Сеанс входа в облако истёк. Войдите снова, чтобы продолжить синхронизацию."
            } else {
                "Your cloud sign-in has expired. Please sign in again to continue syncing."
            }

            SyncErrorCode.OFFLINE_OR_NETWORK -> if (isRu) {
                "Нет подключения к сети или сервер временно недоступен. Проверьте интернет и попробуйте снова."
            } else {
                "Unable to reach the sync service. Check your connection and try again."
            }

            SyncErrorCode.RATE_LIMITED -> if (isRu) {
                "Слишком много запросов к облаку. Подождите немного и попробуйте снова."
            } else {
                "Too many sync requests right now. Please wait a moment and try again."
            }

            SyncErrorCode.FOLDER_UNAVAILABLE -> if (isRu) {
                "Выбранная папка синхронизации недоступна для записи. Проверьте её или выберите другую папку."
            } else {
                "The selected sync folder is unavailable or not writable. Check it or choose another folder."
            }

            SyncErrorCode.PERMISSION_REVOKED -> if (isRu) {
                "Доступ к папке синхронизации был отозван. Выберите папку снова, чтобы восстановить доступ."
            } else {
                "Access to the sync folder was revoked. Choose the folder again to restore access."
            }

            SyncErrorCode.WRONG_PASSPHRASE -> if (isRu) {
                "Не удалось расшифровать копию синхронизации. Проверьте пароль шифрования и попробуйте снова."
            } else {
                "Could not decrypt the sync copy. Check your encryption passphrase and try again."
            }

            SyncErrorCode.PASSPHRASE_MISSING -> if (isRu) {
                "Укажите пароль шифрования, чтобы запустить синхронизацию."
            } else {
                "Enter your encryption passphrase to run sync."
            }

            SyncErrorCode.CORRUPT_SNAPSHOT -> if (isRu) {
                "Копия синхронизации повреждена или имеет неподдерживаемый формат."
            } else {
                "The sync copy is damaged or uses an unsupported format."
            }

            SyncErrorCode.OVERSIZED_SNAPSHOT -> if (isRu) {
                "Файл копии синхронизации превышает допустимый размер."
            } else {
                "The sync copy exceeds the maximum allowed size."
            }

            SyncErrorCode.APP_MISMATCH -> if (isRu) {
                "Копия синхронизации принадлежит другому приложению Pharos."
            } else {
                "This sync copy belongs to a different Pharos app."
            }

            SyncErrorCode.CONFLICT -> if (isRu) {
                "Данные на другом устройстве изменились одновременно. Повторите синхронизацию."
            } else {
                "Data was updated on another device at the same time. Please try syncing again."
            }

            SyncErrorCode.QUOTA_EXCEEDED -> if (isRu) {
                "В облачном хранилище закончилось свободное место. Освободите место и попробуйте снова."
            } else {
                "Your cloud storage is full. Free up some space and try again."
            }

            SyncErrorCode.UPLOAD_FAILED -> if (isRu) {
                "Не удалось сохранить зашифрованную копию синхронизации. Попробуйте снова."
            } else {
                "Could not save the encrypted sync copy. Please try again."
            }

            SyncErrorCode.SYNC_DISABLED -> if (isRu) {
                "Синхронизация отключена в настройках приложения."
            } else {
                "Sync is turned off in app settings."
            }

            SyncErrorCode.HOST_BLOCKED -> if (isRu) {
                "Адрес сервера синхронизации заблокирован политикой безопасности."
            } else {
                "This sync server address is blocked by security policy."
            }

            SyncErrorCode.OFFLINE_EDITION -> if (isRu) {
                "Облачная синхронизация отключена в офлайн-версии. Выберите локальную папку или сохраните резервную копию .phvault."
            } else {
                "Cloud sync is turned off in the Offline edition. Choose a local folder or save a .phvault backup."
            }

            SyncErrorCode.CANCELLED -> if (isRu) {
                "Синхронизация отменена."
            } else {
                "Sync was cancelled."
            }

            SyncErrorCode.UNKNOWN -> if (isRu) {
                "Не удалось завершить синхронизацию. Попробуйте снова."
            } else {
                "Sync could not be completed. Please try again."
            }
        }
    }

    /**
     * Convenience overload accepting a [SyncUserError].
     */
    fun format(
        error: SyncUserError,
        locale: Locale = Locale.getDefault(),
        isOfflineFlavor: Boolean = false
    ): String = format(code = error.code, locale = locale, isOfflineFlavor = isOfflineFlavor)

    /**
     * Maps an HTTP status code to the closest [SyncErrorCode].
     */
    fun fromHttpStatus(statusCode: Int): SyncErrorCode = when (statusCode) {
        401 -> SyncErrorCode.TOKEN_EXPIRED
        403 -> SyncErrorCode.PERMISSION_REVOKED
        404 -> SyncErrorCode.FOLDER_UNAVAILABLE
        409, 412 -> SyncErrorCode.CONFLICT
        413 -> SyncErrorCode.OVERSIZED_SNAPSHOT
        429 -> SyncErrorCode.RATE_LIMITED
        507 -> SyncErrorCode.QUOTA_EXCEEDED
        in 500..599 -> SyncErrorCode.OFFLINE_OR_NETWORK
        else -> SyncErrorCode.UNKNOWN
    }

    /**
     * Normalizes legacy vault/sync count strings and external OS or storage messages
     * into warm, natural RU/EN sentence-case copy.
     *
     * Strips or replaces protocol jargon, HTTP status codes, stack traces, secrets,
     * URLs with query parameters, and local filesystem paths.
     */
    fun formatSyncMessage(
        raw: String,
        isOfflineFlavor: Boolean = false,
        locale: Locale = Locale.getDefault()
    ): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return format(SyncErrorCode.UNKNOWN, locale, isOfflineFlavor)
        }

        if (isCloudUnavailableRaw(trimmed)) {
            val code = if (isOfflineFlavor) {
                SyncErrorCode.OFFLINE_EDITION
            } else {
                SyncErrorCode.CLOUD_NOT_CONFIGURED
            }
            return format(code, locale, isOfflineFlavor)
        }

        normalizeLegacyCountMessage(trimmed)?.let { return it }

        classifyTechnicalError(trimmed)?.let { code ->
            return format(code, locale, isOfflineFlavor)
        }

        if (hasSensitiveOrStructuralNoise(trimmed)) {
            return format(SyncErrorCode.UNKNOWN, locale, isOfflineFlavor)
        }

        return normalizeInlineTerms(trimmed, locale)
    }

    /**
     * Returns `true` only when [raw] is a concise, single-line message free of
     * technical jargon, exception class names, secrets, URLs, and local paths.
     */
    fun isSafeUserMessage(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_USER_MESSAGE_LENGTH) return false
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        if (isCloudUnavailableRaw(trimmed)) return false
        if (trimmed.contains("объектов:", ignoreCase = true)) return false
        if (trimmed.contains("снимок", ignoreCase = true)) return false
        if (trimmed.contains("снимк", ignoreCase = true)) return false
        if (SNAPSHOT_WORD_EN_REGEX.containsMatchIn(trimmed)) return false
        if (HTTP_STATUS_REGEX.containsMatchIn(trimmed)) return false
        if (HTTP_WILDCARD_REGEX.containsMatchIn(trimmed)) return false
        if (hasSensitiveOrStructuralNoise(trimmed)) return false
        if (INLINE_JARGON_REGEX.containsMatchIn(trimmed)) return false
        return true
    }

    private fun isRussianLocale(locale: Locale): Boolean =
        locale.language.equals("ru", ignoreCase = true)

    private fun isCloudUnavailableRaw(text: String): Boolean {
        return text.contains("в этой сборке", ignoreCase = true) ||
            text.contains("in this build", ignoreCase = true) ||
            text.contains("PHAROS_GDRIVE_CLIENT_ID", ignoreCase = true) ||
            text.contains("Google Drive sync is not configured", ignoreCase = true) ||
            text.contains("WebDAV transport is not configured", ignoreCase = true) ||
            text.contains("OAuth client ID", ignoreCase = true)
    }

    private fun normalizeLegacyCountMessage(text: String): String? {
        LEGACY_VAULT_SAVED_RU.matchEntire(text)?.let { m ->
            return "Зашифрованная копия сохранена (записей: ${m.groupValues[1]})"
        }
        LEGACY_VAULT_SAVED_EN.matchEntire(text)?.let { m ->
            return "Encrypted backup saved (${m.groupValues[1]} entries)"
        }
        LEGACY_VAULT_RESTORED_RU.matchEntire(text)?.let { m ->
            return "Восстановлено записей: ${m.groupValues[1]}"
        }
        LEGACY_VAULT_RESTORED_EN.matchEntire(text)?.let { m ->
            return "Restored ${m.groupValues[1]} entries"
        }
        LEGACY_SYNC_CONFLICTS_RU.matchEntire(text)?.let { m ->
            return "Синхронизация завершена (записей: ${m.groupValues[1]}, конфликтов: ${m.groupValues[2]})"
        }
        LEGACY_SYNC_CONFLICTS_EN.matchEntire(text)?.let { m ->
            return "Sync completed (${m.groupValues[1]} entries, ${m.groupValues[2]} conflicts)"
        }
        LEGACY_SYNC_OK_RU.matchEntire(text)?.let { m ->
            return "Синхронизация завершена (записей: ${m.groupValues[1]})"
        }
        LEGACY_SYNC_OK_EN.matchEntire(text)?.let { m ->
            return "Sync completed (${m.groupValues[1]} entries)"
        }
        return null
    }

    private fun classifyTechnicalError(text: String): SyncErrorCode? {
        val lower = text.lowercase(Locale.ROOT)

        if ("cancellationexception" in lower ||
            "user cancelled" in lower ||
            "user canceled" in lower ||
            "operation cancelled" in lower ||
            "operation canceled" in lower
        ) {
            return SyncErrorCode.CANCELLED
        }

        if ("quota exceeded" in lower ||
            "insufficient storage" in lower ||
            "no space left" in lower ||
            "enospc" in lower ||
            "storage quota" in lower
        ) {
            return SyncErrorCode.QUOTA_EXCEEDED
        }

        if ("rate limit" in lower || "too many requests" in lower) {
            return SyncErrorCode.RATE_LIMITED
        }

        HTTP_STATUS_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { status ->
            return fromHttpStatus(status)
        }

        if ("decryptionauthexception" in lower ||
            "aeadbadtagexception" in lower ||
            "badpaddingexception" in lower ||
            "failed to authenticate remote sync" in lower ||
            "wrong passphrase" in lower ||
            "incorrect passphrase" in lower ||
            "decryption failed" in lower
        ) {
            return SyncErrorCode.WRONG_PASSPHRASE
        }

        if ("sync passphrase is unavailable" in lower ||
            "passphrase is unavailable" in lower ||
            "passphrase is missing" in lower
        ) {
            return SyncErrorCode.PASSPHRASE_MISSING
        }

        if ("does not match app identifier" in lower ||
            "app_mismatch" in lower ||
            "app mismatch" in lower
        ) {
            return SyncErrorCode.APP_MISMATCH
        }

        if ("exceeds maximum" in lower ||
            "exceeded maximum" in lower ||
            "payload too large" in lower ||
            "exceeds allowed size" in lower
        ) {
            return SyncErrorCode.OVERSIZED_SNAPSHOT
        }

        if ("corruptsnapshotexception" in lower ||
            "invalid or corrupted" in lower ||
            "corrupt snapshot" in lower ||
            "malformed json" in lower ||
            "unexpected end of json" in lower ||
            "invalid phar02" in lower ||
            "corrupt phar02" in lower ||
            "truncated phar02" in lower
        ) {
            return SyncErrorCode.CORRUPT_SNAPSHOT
        }

        if ("remoteconflictexception" in lower ||
            "changed concurrently" in lower ||
            "etag mismatch" in lower ||
            "precondition failed" in lower
        ) {
            return SyncErrorCode.CONFLICT
        }

        if ("googledriveunauthorizedexception" in lower ||
            "yandexdiskauthexception" in lower ||
            "authorization expired" in lower ||
            "token expired" in lower ||
            "token revoked" in lower ||
            "access token is unavailable" in lower ||
            "access token is invalid" in lower ||
            "oauth token is unavailable" in lower ||
            "oauth token is invalid" in lower ||
            "authorization is required" in lower ||
            "authorization failed" in lower ||
            "reauth_required" in lower ||
            "invalid_grant" in lower
        ) {
            return SyncErrorCode.TOKEN_EXPIRED
        }

        if ("not signed in" in lower || "sign-in required" in lower) {
            return SyncErrorCode.NOT_SIGNED_IN
        }

        if ("persisted saf folder permission" in lower ||
            "permission revoked" in lower ||
            "permission denied" in lower ||
            "securityexception" in lower ||
            "eacces" in lower ||
            "eperm" in lower
        ) {
            return SyncErrorCode.PERMISSION_REVOKED
        }

        if ("truncating write mode" in lower ||
            "expected encrypted vault file but found a directory" in lower ||
            "read-only file system" in lower ||
            "filenotfoundexception" in lower ||
            "folder is not writable" in lower ||
            "directory not found" in lower ||
            "erofs" in lower ||
            "enoent" in lower
        ) {
            return SyncErrorCode.FOLDER_UNAVAILABLE
        }

        if ("syncconsentrequiredexception" in lower || "sync consent is disabled" in lower) {
            return SyncErrorCode.SYNC_DISABLED
        }

        if ("hostnotallowedexception" in lower || "host is blocked" in lower) {
            return SyncErrorCode.HOST_BLOCKED
        }

        if ("failed to upload encrypted sync" in lower || "upload_failed" in lower) {
            return SyncErrorCode.UPLOAD_FAILED
        }

        if ("unknownhostexception" in lower ||
            "sockettimeoutexception" in lower ||
            "connectexception" in lower ||
            "sslexception" in lower ||
            "sslhandshakeexception" in lower ||
            "noroutetohostexception" in lower ||
            "ioexception" in lower ||
            "sync network operation failed" in lower ||
            "network is unreachable" in lower ||
            "connection refused" in lower ||
            "connection reset" in lower ||
            "timed out" in lower
        ) {
            return SyncErrorCode.OFFLINE_OR_NETWORK
        }

        if (lower == "sync operation failed") {
            return SyncErrorCode.UNKNOWN
        }

        return null
    }

    private fun hasSensitiveOrStructuralNoise(text: String): Boolean {
        if (text.length > MAX_USER_MESSAGE_LENGTH) return true
        if (text.any { it.code < 0x20 || it.code == 0x7F }) return true
        if (HTTP_WILDCARD_REGEX.containsMatchIn(text)) return true
        if (STACK_FRAME_REGEX.containsMatchIn(text)) return true
        if (EXCEPTION_CLASS_REGEX.containsMatchIn(text)) return true
        if (SENSITIVE_OR_URL_REGEX.containsMatchIn(text)) return true
        if (LOCAL_PATH_REGEX.containsMatchIn(text)) return true
        if (INTERNAL_FORMAT_REGEX.containsMatchIn(text)) return true
        return false
    }

    private fun normalizeInlineTerms(text: String, locale: Locale): String {
        val isRu = isRussianLocale(locale)
        val replaced = text
            .replace("снимков синхронизации", "копий синхронизации", ignoreCase = true)
            .replace("снимка синхронизации", "копии синхронизации", ignoreCase = true)
            .replace("снимок синхронизации", "копию синхронизации", ignoreCase = true)
            .replace("снимок", "копия", ignoreCase = true)
            .replace("synced snapshots", "sync copies", ignoreCase = true)
            .replace("sync snapshot", "sync copy", ignoreCase = true)
            .replace(SNAPSHOT_WORD_EN_REGEX, if (isRu) "копия синхронизации" else "sync copy")
            .replace(INLINE_JARGON_REGEX) { match ->
                when (match.value.uppercase(Locale.ROOT)) {
                    "SAF" -> if (isRu) "локальная папка" else "local folder"
                    "OAUTH" -> if (isRu) "вход в облако" else "cloud sign-in"
                    "WEBDAV" -> if (isRu) "сервер синхронизации" else "sync server"
                    "E2EE", "AES-256-GCM", "AES", "GCM" -> if (isRu) "шифрование" else "encryption"
                    "PBKDF2", "KDF" -> if (isRu) "пароль" else "passphrase"
                    "HLC" -> if (isRu) "метка времени" else "timestamp"
                    "SHA-256" -> if (isRu) "контрольная сумма" else "checksum"
                    "UTF-8" -> if (isRu) "текст" else "text"
                    "PROVIDER" -> if (isRu) "сервис синхронизации" else "sync service"
                    else -> match.value
                }
            }
        return MULTI_SPACE_REGEX.replace(replaced, " ").trim()
    }
}
