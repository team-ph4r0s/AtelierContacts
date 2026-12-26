package team.pharos.files.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import team.pharos.design.components.PharosCalloutTone
import team.pharos.design.components.PharosGuideCallout
import team.pharos.design.components.PharosGuideItem
import team.pharos.design.components.PharosGuideSection
import team.pharos.design.components.PharosGuideTable
import team.pharos.design.components.PharosHelpGuideScreen

@Composable
fun FilesHelpGuideScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }
    val sections = remember(isRu) {
        if (isRu) buildRussianFilesGuideSections() else buildEnglishFilesGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosFiles",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

private fun buildEnglishFilesGuideSections(): List<PharosGuideSection> = listOf(
    workspaceAndFoldersSectionEn(),
    vaultsAndArchivesSectionEn(),
    checksumsSectionEn(),
    remoteStorageSecuritySectionEn(),
    sshKeysAndTofuSectionEn(),
    privacyAndEditionsSectionEn()
)

private fun buildRussianFilesGuideSections(): List<PharosGuideSection> = listOf(
    workspaceAndFoldersSectionRu(),
    vaultsAndArchivesSectionRu(),
    checksumsSectionRu(),
    remoteStorageSecuritySectionRu(),
    sshKeysAndTofuSectionRu(),
    privacyAndEditionsSectionRu()
)

private fun workspaceAndFoldersSectionEn() = PharosGuideSection(
    id = "workspace_folders",
    title = "Local workspace & linked folders",
    summary = "Multi-tab browsing, sorting, hidden files, and why broad all-files permission is never requested",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "workspace_tabs",
            title = "Managing files in tabs",
            body = "The Files tab opens a private local workspace dedicated to PharosFiles. " +
                "Open multiple folder tabs to jump between directories while copying, renaming, importing, or packaging items. " +
                "You can switch between list and grid layouts, toggle hidden dot-files, and sort by name, date, or size.",
            keywords = listOf(
                "workspace", "local", "files", "folders", "tabs", "copy", "move",
                "rename", "delete", "import", "grid", "list", "sort", "hidden"
            )
        ),
        PharosGuideItem(
            id = "linked_folders_no_manage_storage",
            title = "Linked folders & least-privilege access",
            body = "PharosFiles intentionally does NOT request MANAGE_EXTERNAL_STORAGE (Android's all-files access permission). " +
                "Instead, you explicitly choose external folders through the system folder picker. " +
                "Access stays strictly limited to the folders you grant — the app cannot scan unrelated photos, downloads, or documents across your device.",
            keywords = listOf(
                "MANAGE_EXTERNAL_STORAGE", "permission", "all files", "storage",
                "external folder", "linked folder", "picker", "least privilege", "security"
            ),
            callout = PharosGuideCallout(
                title = "Why this protects your device",
                body = "Skipping broad storage permission limits the blast radius of any file operation to your own workspace and the exact folders you select.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun workspaceAndFoldersSectionRu() = PharosGuideSection(
    id = "workspace_folders",
    title = "Локальная рабочая область и внешние папки",
    summary = "Вкладки папок, сортировка, скрытые файлы и почему не запрашивается доступ ко всем файлам",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "workspace_tabs",
            title = "Работа с файлами во вкладках",
            body = "Вкладка «Файлы» открывает изолированную локальную рабочую область PharosFiles. " +
                "Открывайте несколько вкладок для быстрого перехода между каталогами, копирования, переименования, импорта и создания архивов. " +
                "Можно переключаться между списком и сеткой, показывать скрытые файлы с точкой в начале имени и сортировать по имени, дате или размеру.",
            keywords = listOf(
                "рабочая область", "локально", "файлы", "папки", "вкладки", "копирование",
                "перемещение", "переименование", "удаление", "импорт", "сетка", "список", "сортировка", "скрытые"
            )
        ),
        PharosGuideItem(
            id = "linked_folders_no_manage_storage",
            title = "Внешние папки и минимальные разрешения",
            body = "PharosFiles намеренно НЕ запрашивает разрешение MANAGE_EXTERNAL_STORAGE (доступ ко всем файлам устройства). " +
                "Вместо этого вы сами выбираете нужные внешние папки через системный диалог Android. " +
                "Доступ остаётся строго ограничен выбранными каталогами — приложение не видит остальные фотографии, загрузки и документы на телефоне.",
            keywords = listOf(
                "MANAGE_EXTERNAL_STORAGE", "разрешение", "доступ ко всем файлам", "хранилище",
                "внешняя папка", "системный выбор", "безопасность", "минимальные права"
            ),
            callout = PharosGuideCallout(
                title = "Защита данных на устройстве",
                body = "Отказ от полного доступа к памяти ограничивает работу приложения только вашей рабочей областью и явно выбранными папками.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun vaultsAndArchivesSectionEn() = PharosGuideSection(
    id = "vaults_archives",
    title = "Encrypted vaults (.phvault) & archives",
    summary = "Create, inspect, and extract .phvault, ZIP, and TAR archives with streaming safety",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "vault_formats",
            title = "Choosing between .phvault, ZIP, and TAR",
            body = "Select one or more files or folders in the browser (or open the Vault tab) to package them into an archive. " +
                "Use .phvault when you want strong passphrase-based encryption for sensitive files before sharing or backing them up. " +
                "Use ZIP or TAR for ordinary unencrypted packaging and compatibility with other tools.",
            keywords = listOf(
                "vault", "phvault", "archive", "zip", "tar", "encrypt",
                "encrypted", "passphrase", "extract", "inspect", "compress", "backup"
            ),
            table = PharosGuideTable(
                headers = listOf("Format", "Encrypted", "Inspect contents", "Best for"),
                rows = listOf(
                    listOf(".phvault", "Yes (your passphrase)", "Yes, after unlocking", "Private backups and sensitive transfers"),
                    listOf("ZIP", "No", "Yes", "Everyday sharing across phones and PCs"),
                    listOf("TAR", "No", "Yes", "Preserving folder structure without compression")
                ),
                caption = "Scroll horizontally to see every column."
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Streaming safety & forgotten passphrases",
            body = "Archives are processed as streams directly on disk instead of loading everything into memory, which keeps large files responsive. " +
                "During extraction, PharosFiles rejects entries that attempt to write outside the destination folder or expand beyond safe size limits.",
            keywords = listOf(
                "streaming", "large files", "memory", "safe extraction",
                "path traversal", "limit", "passphrase", "forgot", "recovery"
            ),
            callout = PharosGuideCallout(
                title = "Forgotten passphrases cannot be recovered",
                body = "PharosFiles never stores or sends your .phvault passphrase and has no reset mechanism. Store a copy of your passphrase somewhere safe.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun vaultsAndArchivesSectionRu() = PharosGuideSection(
    id = "vaults_archives",
    title = "Зашифрованные хранилища (.phvault) и архивы",
    summary = "Создание, просмотр и распаковка .phvault, ZIP и TAR с безопасной потоковой обработкой",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "vault_formats",
            title = "Когда выбрать .phvault, ZIP или TAR",
            body = "Выберите файлы или папки в проводнике (или откройте вкладку «Хранилище»), чтобы упаковать их в архив. " +
                "Используйте .phvault для надёжного шифрования личных документов с вашей парольной фразой перед отправкой или резервным копированием. " +
                "Используйте ZIP или TAR для обычной упаковки без шифрования и совместимости с другими программами.",
            keywords = listOf(
                "хранилище", "phvault", "архив", "zip", "tar", "шифрование",
                "зашифрованный", "пароль", "парольная фраза", "распаковка", "просмотр", "копия"
            ),
            table = PharosGuideTable(
                headers = listOf("Формат", "Шифрование", "Просмотр содержимого", "Для чего подходит"),
                rows = listOf(
                    listOf(".phvault", "Да (ваша парольная фраза)", "Да, после ввода пароля", "Приватные копии и передача личных файлов"),
                    listOf("ZIP", "Нет", "Да", "Повседневный обмен между телефоном и ПК"),
                    listOf("TAR", "Нет", "Да", "Сохранение структуры папок без сжатия")
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Потоковая безопасность и забытые пароли",
            body = "Архивы обрабатываются потоком прямо с диска без загрузки всего содержимого в память, поэтому большие файлы не замедляют устройство. " +
                "При распаковке PharosFiles блокирует записи, пытающиеся выйти за пределы целевой папки или превысить безопасные лимиты размера.",
            keywords = listOf(
                "потоковая", "большие файлы", "память", "безопасная распаковка",
                "выход за пределы", "лимит", "парольная фраза", "забыл пароль", "восстановление"
            ),
            callout = PharosGuideCallout(
                title = "Забытую парольную фразу нельзя восстановить",
                body = "PharosFiles не хранит и не передаёт пароли от .phvault и не имеет кнопки сброса. Сохраните парольную фразу в надёжном месте.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun checksumsSectionEn() = PharosGuideSection(
    id = "checksums_verification",
    title = "Checksums & file verification",
    summary = "Compute SHA-256 and SHA-512 fingerprints locally to confirm file integrity",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "checksum_how_to",
            title = "Verifying files with SHA-256 and SHA-512",
            body = "Open a file's menu in the browser and choose Checksums to calculate its SHA-256 and SHA-512 values entirely on your device. " +
                "Compare the result with the checksum published by the file's author or recorded before a transfer. " +
                "Even a single changed byte produces a completely different fingerprint.",
            keywords = listOf(
                "checksum", "hash", "sha-256", "sha256", "sha-512", "sha512",
                "verify", "integrity", "corrupted", "tampered", "copy"
            ),
            callout = PharosGuideCallout(
                title = "Tip for large transfers",
                body = "Copy the checksum before uploading or moving a large archive, then recalculate it on the destination copy to confirm zero corruption.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun checksumsSectionRu() = PharosGuideSection(
    id = "checksums_verification",
    title = "Контрольные суммы и проверка файлов",
    summary = "Локальный расчёт SHA-256 и SHA-512 для подтверждения целостности данных",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "checksum_how_to",
            title = "Проверка файлов через SHA-256 и SHA-512",
            body = "Откройте меню файла в проводнике и выберите «Контрольные суммы», чтобы вычислить значения SHA-256 и SHA-512 прямо на устройстве. " +
                "Сравните результат со значением от автора файла или с сохранённой суммой до переноса. " +
                "Даже один изменённый байт даст совершенно другую строку.",
            keywords = listOf(
                "контрольная сумма", "хэш", "sha-256", "sha256", "sha-512", "sha512",
                "проверка", "целостность", "повреждён", "подмена", "копировать"
            ),
            callout = PharosGuideCallout(
                title = "Совет для больших файлов",
                body = "Скопируйте контрольную сумму до отправки крупного архива, а затем пересчитайте её у копии, чтобы убедиться в отсутствии повреждений.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun remoteStorageSecuritySectionEn() = PharosGuideSection(
    id = "remote_storage_security",
    title = "Remote storage security comparison",
    summary = "SFTP, FTPS, WebDAV HTTPS, SMB 2/3, and why plain FTP is disabled by default (standard edition only)",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "remote_protocol_table",
            title = "Comparing remote storage protocols",
            body = "Remote storage is available exclusively in the standard edition. " +
                "The offline edition has zero network permissions and hides the Remote tab completely. " +
                "Whenever possible, choose an encrypted protocol with certificate or host-key verification.",
            keywords = listOf(
                "remote", "sftp", "ftps", "explicit", "implicit", "webdav", "https",
                "smb", "smb2", "smb3", "ftp", "plain ftp", "tls", "encrypted",
                "standard", "offline", "comparison", "security", "server", "nas"
            ),
            table = PharosGuideTable(
                headers = listOf("Protocol", "Transport encryption", "Authentication & verification", "Default status"),
                rows = listOf(
                    listOf("SFTP", "Encrypted (SSH)", "SSH key or password + TOFU host-key pinning", "Recommended"),
                    listOf("FTPS (Explicit / Implicit)", "Encrypted (TLS)", "Password + TLS certificate verification", "Enabled"),
                    listOf("WebDAV HTTPS", "Encrypted (TLS)", "Password + TLS certificate verification", "Enabled"),
                    listOf("SMB 2/3", "Signing + encryption", "Account credentials with SMB signing/encryption", "Enabled"),
                    listOf("Plain FTP", "Unencrypted (cleartext)", "Password and files travel unencrypted", "Disabled by default")
                ),
                caption = "Scroll horizontally to see every column. Plain FTP requires explicit opt-in."
            ),
            callout = PharosGuideCallout(
                title = "Plain FTP warning",
                body = "Plain FTP sends usernames, passwords, and file contents without encryption. It stays disabled by default and should only be enabled temporarily on a fully trusted isolated network.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun remoteStorageSecuritySectionRu() = PharosGuideSection(
    id = "remote_storage_security",
    title = "Сравнение безопасности удалённых хранилищ",
    summary = "SFTP, FTPS, WebDAV HTTPS, SMB 2/3 и почему обычный FTP отключён по умолчанию (только версия standard)",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "remote_protocol_table",
            title = "Сравнение протоколов удалённого доступа",
            body = "Удалённые хранилища доступны только в стандартной версии (standard). " +
                "Офлайн-версия (offline) полностью лишена сетевых разрешений и не показывает вкладку «Удалённые». " +
                "Всегда отдавайте предпочтение зашифрованным протоколам с проверкой сертификата или ключа сервера.",
            keywords = listOf(
                "удалённые", "sftp", "ftps", "explicit", "implicit", "webdav", "https",
                "smb", "smb2", "smb3", "ftp", "обычный ftp", "tls", "шифрование",
                "standard", "offline", "сравнение", "безопасность", "сервер", "nas"
            ),
            table = PharosGuideTable(
                headers = listOf("Протокол", "Шифрование канала", "Вход и проверка сервера", "По умолчанию"),
                rows = listOf(
                    listOf("SFTP", "Шифруется (SSH)", "SSH-ключ или пароль + TOFU-фиксация ключа", "Рекомендуется"),
                    listOf("FTPS (Explicit / Implicit)", "Шифруется (TLS)", "Пароль + проверка TLS-сертификата", "Включён"),
                    listOf("WebDAV HTTPS", "Шифруется (TLS)", "Пароль + проверка TLS-сертификата", "Включён"),
                    listOf("SMB 2/3", "Подпись + шифрование", "Учётные данные с подписью и шифрованием SMB", "Включён"),
                    listOf("Обычный FTP", "Без шифрования", "Пароль и файлы передаются открытым текстом", "Отключён")
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы. Обычный FTP требует явного включения."
            ),
            callout = PharosGuideCallout(
                title = "Предупреждение об обычном FTP",
                body = "Обычный FTP передаёт логин, пароль и содержимое файлов без шифрования. Он отключён по умолчанию — включайте его вручную только в полностью доверенной изолированной сети.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun sshKeysAndTofuSectionEn() = PharosGuideSection(
    id = "ssh_keys_tofu",
    title = "SSH keys & TOFU host-key guide",
    summary = "Ed25519 vs RSA-4096, public-only (.pub) export, and handling host-key mismatch warnings",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "ed25519_vs_rsa",
            title = "Ed25519 vs RSA-4096 & .pub-only export",
            body = "When configuring SFTP key authentication, you can generate or import a key pair on your device. " +
                "Only the public key (.pub) is meant to be exported and placed in your server's authorized_keys file. " +
                "Your private key stays protected inside encrypted app storage and is never exported in plain form.",
            keywords = listOf(
                "ssh", "key", "ed25519", "rsa", "rsa-4096", "pub", "public key",
                "private key", "authorized_keys", "export", "sftp"
            ),
            table = PharosGuideTable(
                headers = listOf("Key type", "Speed & size", "Compatibility", "Recommendation"),
                rows = listOf(
                    listOf("Ed25519", "Compact and very fast", "Modern OpenSSH & NAS servers", "Default choice"),
                    listOf("RSA-4096", "Larger key, slower signing", "Older SSH servers lacking Ed25519", "Use only for legacy servers")
                )
            )
        ),
        PharosGuideItem(
            id = "tofu_mismatch",
            title = "What TOFU host-key mismatch warnings mean",
            body = "TOFU (Trust On First Use) records your server's SSH host-key fingerprint the first time you connect, then checks every future session against that saved pin. " +
                "If the server later presents a different key, PharosFiles blocks the connection immediately. " +
                "A mismatch happens either after an intentional server rebuild/key rotation or during an interception attempt on the network.",
            keywords = listOf(
                "tofu", "pin", "pinning", "host key", "mismatch", "changed",
                "fingerprint", "warning", "mitm", "interception", "blocked", "replace"
            ),
            callout = PharosGuideCallout(
                title = "Do not blindly replace pins",
                body = "Never overwrite a saved host-key pin just to make a warning disappear. First confirm the new fingerprint directly on your server or through a trusted administrator channel, then update the pin only if it matches.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun sshKeysAndTofuSectionRu() = PharosGuideSection(
    id = "ssh_keys_tofu",
    title = "SSH-ключи и проверка TOFU",
    summary = "Ed25519 и RSA-4096, экспорт только .pub и что делать при предупреждении о смене ключа сервера",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "ed25519_vs_rsa",
            title = "Ed25519 vs RSA-4096 и экспорт только .pub",
            body = "Для входа по ключу SFTP можно создать или импортировать пару ключей на устройстве. " +
                "Для экспорта предназначен только открытый ключ (.pub) — именно его нужно добавить в файл authorized_keys на сервере. " +
                "Закрытый ключ хранится внутри защищённого хранилища приложения и не экспортируется.",
            keywords = listOf(
                "ssh", "ключ", "ed25519", "rsa", "rsa-4096", "pub", "открытый ключ",
                "закрытый ключ", "authorized_keys", "экспорт", "sftp"
            ),
            table = PharosGuideTable(
                headers = listOf("Тип ключа", "Размер и скорость", "Совместимость", "Рекомендация"),
                rows = listOf(
                    listOf("Ed25519", "Компактный и очень быстрый", "Современные серверы OpenSSH и NAS", "Выбор по умолчанию"),
                    listOf("RSA-4096", "Крупнее и медленнее", "Старые SSH-серверы без Ed25519", "Только для старых серверов")
                )
            )
        ),
        PharosGuideItem(
            id = "tofu_mismatch",
            title = "Что означает несовпадение ключа сервера (TOFU)",
            body = "TOFU (доверие при первом подключении) запоминает отпечаток ключа SSH-сервера при первом входе и сверяет с ним каждое следующее подключение. " +
                "Если сервер позже предъявит другой ключ, PharosFiles сразу заблокирует соединение. " +
                "Несовпадение возникает либо после переустановки сервера и плановой смены ключей, либо при попытке перехвата соединения в сети.",
            keywords = listOf(
                "tofu", "пин", "фиксация", "ключ сервера", "несовпадение", "изменился",
                "отпечаток", "предупреждение", "перехват", "блокировка", "заменить"
            ),
            callout = PharosGuideCallout(
                title = "Не заменяйте сохранённый ключ вслепую",
                body = "Не перезаписывайте фиксацию ключа только ради того, чтобы убрать предупреждение. Сначала сверьте новый отпечаток напрямую на сервере или через доверенный канал связи, и обновляйте ключ лишь при полном совпадении.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy, editions & Network log",
    summary = "Offline vs standard editions, zero telemetry, and local outbound request logging",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_zero_telemetry",
            title = "Offline vs standard edition",
            body = "The offline edition removes network access completely: remote storage and release checks do not exist there. " +
                "Local browsing, linked folders, encrypted .phvault vaults, ZIP/TAR archives, and SHA-256/SHA-512 checksums work identically in both editions. " +
                "The standard edition adds optional remote storage connections and optional GitHub release checks.",
            keywords = listOf(
                "offline", "standard", "edition", "network", "internet",
                "updates", "releases", "remote", "privacy"
            )
        ),
        PharosGuideItem(
            id = "network_log_and_no_telemetry",
            title = "Zero telemetry & Network log",
            body = "PharosFiles contains zero analytics, zero ads, zero trackers, and zero background profiling. " +
                "Open Settings -> Privacy & data -> Network log to inspect outbound requests made by the app (such as release checks in the standard edition). " +
                "Passphrases, SSH keys, file contents, and credentials are never recorded in the log.",
            keywords = listOf(
                "telemetry", "analytics", "ads", "trackers", "zero telemetry",
                "network log", "audit", "requests", "privacy", "local"
            )
        )
    )
)

private fun privacyAndEditionsSectionRu() = PharosGuideSection(
    id = "privacy_editions",
    title = "Приватность, версии и журнал сети",
    summary = "Офлайн- и стандартная версии, отсутствие телеметрии и локальный журнал исходящих запросов",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "editions_zero_telemetry",
            title = "Офлайн- и стандартная версии",
            body = "Офлайн-версия (offline) полностью лишена доступа к сети: в ней отсутствуют удалённые хранилища и проверка обновлений. " +
                "Локальные файлы, внешние папки, зашифрованные хранилища .phvault, архивы ZIP/TAR и контрольные суммы SHA-256/SHA-512 работают одинаково в обеих версиях. " +
                "Стандартная версия (standard) добавляет подключение к удалённым хранилищам и необязательную проверку обновлений на GitHub.",
            keywords = listOf(
                "офлайн", "стандартная", "offline", "standard", "версия", "сеть",
                "интернет", "обновления", "релизы", "удалённые", "приватность"
            )
        ),
        PharosGuideItem(
            id = "network_log_and_no_telemetry",
            title = "Без телеметрии и журнал сети",
            body = "В PharosFiles нет аналитики, рекламы, трекеров и скрытого сбора данных. " +
                "Откройте «Настройки» -> «Приватность и данные» -> «Журнал сети», чтобы просматривать исходящие запросы приложения (например, проверку релизов в стандартной версии). " +
                "Парольные фразы, SSH-ключи, содержимое файлов и учётные данные в журнал не попадают.",
            keywords = listOf(
                "телеметрия", "аналитика", "реклама", "трекеры", "без телеметрии",
                "журнал сети", "аудит", "запросы", "приватность", "локально"
            )
        )
    )
)
