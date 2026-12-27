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
    arcaSafeOpeningSectionEn(),
    vaultsAndArchivesSectionEn(),
    vaultCiphersAndKeystoreSectionEn(),
    checksumsSectionEn(),
    remoteStorageSecuritySectionEn(),
    sshKeysAndTofuSectionEn(),
    privacyAndEditionsSectionEn()
)

private fun buildRussianFilesGuideSections(): List<PharosGuideSection> = listOf(
    workspaceAndFoldersSectionRu(),
    arcaSafeOpeningSectionRu(),
    vaultsAndArchivesSectionRu(),
    vaultCiphersAndKeystoreSectionRu(),
    checksumsSectionRu(),
    remoteStorageSecuritySectionRu(),
    sshKeysAndTofuSectionRu(),
    privacyAndEditionsSectionRu()
)

private fun workspaceAndFoldersSectionEn() = PharosGuideSection(
    id = "workspace_folders",
    title = "Workspace",
    summary = "Local workspace & linked folders: multi-tab browsing, sorting, hidden files, and why all-files permission is never requested",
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
    title = "Папки",
    summary = "Локальная рабочая область и внешние папки: вкладки, сортировка, скрытые файлы и без доступа ко всем файлам",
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

private fun arcaSafeOpeningSectionEn() = PharosGuideSection(
    id = "arca_safe_opening",
    title = "Safe opening (Arca)",
    summary = "Why unknown files open only through Arca's zero-import Wasm sandbox, how to install it via PharosSuite, and the optional toggle",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "why_open_only_in_arca",
            title = "Why opening files only via Arca protects your device",
            body = "Documents from outside sources — PDFs, images, office files, or archives — can trigger memory or parser bugs in ordinary viewers. " +
                "By default, PharosFiles hands documents strictly to Arca, which decodes and renders them using Safe Rust inside a zero-import WebAssembly (Wasm) sandbox with zero Android permissions and no network access. " +
                "Before opening a file, PharosFiles also verifies Arca's signing certificate so unofficial copies cannot intercept your documents.",
            keywords = listOf(
                "arca", "sandbox", "wasm", "webassembly", "rust", "safe rust",
                "permissions", "zero permissions", "signature", "viewer", "pdf", "security", "safe opening"
            ),
            callout = PharosGuideCallout(
                title = "Contained by design",
                body = "Even if a file is malformed or hostile, it stays isolated inside Arca's sandbox without access to your files, contacts, clipboard, or internet.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "arca_install_and_toggle",
            title = "Installing Arca and changing the mode",
            body = "If Arca is missing or has an unverified signature, PharosFiles shows a calm prompt with a one-tap «Install Arca via PharosSuite» button (falling back to the official GitHub releases page if PharosSuite is not installed). " +
                "You can check Arca's live status or adjust the «Open files only in Arca» switch in Settings → Safe file opening via Arca. " +
                "If you turn the toggle off, you can still pick «Open in Arca» anytime from any file's actions menu.",
            keywords = listOf(
                "install", "pharossuite", "toggle", "disable", "settings", "menu",
                "untrusted", "signature", "github", "releases", "open in arca"
            )
        )
    )
)

private fun arcaSafeOpeningSectionRu() = PharosGuideSection(
    id = "arca_safe_opening",
    title = "Открытие через Arca",
    summary = "Почему неизвестные файлы открываются только в песочнице Arca, как установить её через PharosSuite и как работает переключатель",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "why_open_only_in_arca",
            title = "Зачем открывать файлы только через Arca",
            body = "Документы из внешних источников — PDF, изображения, офисные файлы и архивы — могут вызывать ошибки разбора и уязвимости в обычных просмотрщиках. " +
                "По умолчанию PharosFiles передаёт файлы только в Arca: просмотр выполняется на Safe Rust внутри изолированной песочницы WebAssembly (Wasm) без импортов, без разрешений Android и без доступа к сети. " +
                "Перед передачей файла PharosFiles дополнительно проверяет подпись приложения, чтобы неофициальная сборка не могла перехватить документ.",
            keywords = listOf(
                "arca", "песочница", "wasm", "webassembly", "rust", "safe rust",
                "разрешения", "без разрешений", "подпись", "просмотрщик", "pdf", "безопасность"
            ),
            callout = PharosGuideCallout(
                title = "Изоляция на уровне архитектуры",
                body = "Даже повреждённый или вредоносный файл остаётся внутри песочницы Arca и не получает доступа к вашим файлам, контактам или интернету.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "arca_install_and_toggle",
            title = "Установка Arca и настройка режима",
            body = "Если Arca не установлен или его подпись не совпадает с официальной, PharosFiles покажет уведомление с кнопкой «Установить Arca через PharosSuite» (если PharosSuite не установлен, откроется официальная страница релизов на GitHub). " +
                "Проверить статус Arca и переключить режим «Открывать файлы только через Arca» можно в разделе «Настройки» → «Открытие файлов через Arca». " +
                "Даже при выключенном переключателе пункт «Открыть в Arca» остаётся доступен в меню каждого файла.",
            keywords = listOf(
                "установка", "pharossuite", "переключатель", "отключить", "настройки", "меню",
                "подпись", "неофициальная", "github", "релизы", "открыть в arca"
            )
        )
    )
)

private fun vaultsAndArchivesSectionEn() = PharosGuideSection(
    id = "vaults_archives",
    title = "Vaults",
    summary = "Create, inspect, and extract encrypted .phvault vaults, ZIP, and TAR archives with streaming safety",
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
                headers = listOf("Format", "Encrypted", "Best for"),
                rows = listOf(
                    listOf(".phvault", "Yes (passphrase)", "Private backups; inspect after unlock"),
                    listOf("ZIP", "No", "Everyday sharing; inspect anytime"),
                    listOf("TAR", "No", "Folder structure, no compression; inspect anytime")
                )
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
    title = "Хранилища",
    summary = "Создание, просмотр и распаковка зашифрованных .phvault, архивов ZIP и TAR с потоковой безопасностью",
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
                headers = listOf("Формат", "Шифрование", "Для чего подходит"),
                rows = listOf(
                    listOf(".phvault", "Да (пароль)", "Приватные копии; просмотр после открытия"),
                    listOf("ZIP", "Нет", "Обмен между устройствами; просмотр всегда"),
                    listOf("TAR", "Нет", "Структура папок без сжатия; просмотр всегда")
                )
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

private fun vaultCiphersAndKeystoreSectionEn() = PharosGuideSection(
    id = "vault_ciphers_and_keystore",
    title = "Archive ciphers & credentials",
    summary = "Choosing AES-256-GCM, Kuznyechik, or Cascade for .phvault, v2.0.0 compatibility, and Android Keystore protection",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "vault_cipher_choices",
            title = "Comparing .phvault encryption algorithms",
            body = "When creating a .phvault archive, you can choose between three authenticated encryption suites. " +
                "All three derive keys from your passphrase on-device and detect the chosen cipher automatically when you open the archive. " +
                "Archives created with AES-256-GCM keep the PHAR02 container format for backward compatibility with v2.0.0; " +
                "Kuznyechik and Cascade use the PHAR03 header supported in this version and newer.",
            keywords = listOf(
                "cipher", "algorithm", "aes", "aes-256-gcm", "kuznyechik", "gost",
                "34.12-2015", "cascade", "hkdf", "hmac", "phar02", "phar03", "v2.0.0", "compatibility"
            ),
            table = PharosGuideTable(
                headers = listOf("Algorithm", "How it works", "When to pick"),
                rows = listOf(
                    listOf(
                        "AES-256-GCM",
                        "Hardware-accelerated AEAD (PHAR02)",
                        "Everyday default, fastest on large archives, compatible with v2.0.0"
                    ),
                    listOf(
                        "Kuznyechik (GOST R 34.12-2015)",
                        "256-bit block cipher in CTR mode + HMAC-SHA256 (EtM, PHAR03)",
                        "When GOST standard or an alternative cipher family is preferred"
                    ),
                    listOf(
                        "Cascade: AES-256-GCM + Kuznyechik",
                        "Two independent HKDF-SHA256 keys: inner Kuznyechik + EtM, outer AES-256-GCM (PHAR03)",
                        "Maximum defense-in-depth for high-value backups"
                    )
                ),
                caption = "Existing v2.0.0 and older .phvault archives continue to open as AES-256-GCM."
            )
        ),
        PharosGuideItem(
            id = "credential_keystore_protection",
            title = "How remote passwords & SSH keys are stored",
            body = "Saved remote storage passwords and SSH private keys are encrypted with a non-exportable AES-256-GCM key managed by Android Keystore before being written to device-private app storage. " +
                "System backups and automatic device transfers are disabled for app data, so credentials are not copied to cloud backups. " +
                "Passwords, passphrases, and private keys are never written to app logs or the Network audit log.",
            keywords = listOf(
                "keystore", "android keystore", "password", "credentials", "ssh",
                "private key", "backup", "logs", "security", "strongbox"
            ),
            callout = PharosGuideCallout(
                title = "Not included in backups or logs",
                body = "Because keys stay bound to this device's Keystore and Android Auto Backup is disabled, saved server credentials must be entered again if you move to a new phone.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun vaultCiphersAndKeystoreSectionRu() = PharosGuideSection(
    id = "vault_ciphers_and_keystore",
    title = "Шифры и ключи доступа",
    summary = "Выбор AES-256-GCM, Кузнечика или Каскада для .phvault, совместимость с v2.0.0 и защита в Android Keystore",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "vault_cipher_choices",
            title = "Сравнение алгоритмов шифрования .phvault",
            body = "При создании архива .phvault можно выбрать один из трёх алгоритмов с проверкой подлинности. " +
                "Во всех вариантах ключи выводятся из парольной фразы локально на устройстве, а нужный шифр автоматически определяется по заголовку файла при открытии. " +
                "Архивы AES-256-GCM сохраняют формат контейнера PHAR02 для обратной совместимости с v2.0.0; " +
                "Кузнечик и Каскад используют заголовок PHAR03, поддерживаемый этой и более новыми версиями.",
            keywords = listOf(
                "шифр", "алгоритм", "aes", "aes-256-gcm", "кузнечик", "гост",
                "34.12-2015", "каскад", "hkdf", "hmac", "phar02", "phar03", "v2.0.0", "совместимость"
            ),
            table = PharosGuideTable(
                headers = listOf("Алгоритм", "Как устроен", "Когда выбрать"),
                rows = listOf(
                    listOf(
                        "AES-256-GCM",
                        "Аппаратное AEAD-шифрование (PHAR02)",
                        "Вариант по умолчанию: максимальная скорость и совместимость с v2.0.0"
                    ),
                    listOf(
                        "Кузнечик (ГОСТ Р 34.12-2015)",
                        "256-битный блочный шифр CTR + HMAC-SHA256 (EtM, PHAR03)",
                        "Если нужен стандарт ГОСТ или альтернативное семейство шифров"
                    ),
                    listOf(
                        "Каскад: AES-256-GCM + Кузнечик",
                        "Два независимых ключа HKDF-SHA256: внутри Кузнечик + EtM, снаружи AES-256-GCM (PHAR03)",
                        "Максимальная эшелонированная защита важных резервных копий"
                    )
                ),
                caption = "Существующие архивы .phvault из v2.0.0 и более ранних версий открываются как AES-256-GCM."
            )
        ),
        PharosGuideItem(
            id = "credential_keystore_protection",
            title = "Как защищены пароли и SSH-ключи",
            body = "Сохранённые пароли от удалённых серверов и закрытые SSH-ключи шифруются неизвлекаемым ключом AES-256-GCM из Android Keystore перед записью в закрытое хранилище приложения. " +
                "Системное резервное копирование и автоматический перенос данных приложения отключены, поэтому учётные данные не попадают в облачные копии. " +
                "Пароли, парольные фразы и закрытые ключи никогда не записываются в журналы работы или журнал сети.",
            keywords = listOf(
                "keystore", "android keystore", "пароль", "учётные данные", "ssh",
                "закрытый ключ", "резервная копия", "логи", "журнал", "безопасность"
            ),
            callout = PharosGuideCallout(
                title = "Без попадания в бэкапы и логи",
                body = "Ключи привязаны к Android Keystore конкретного устройства, а автокопирование Android отключено. При переезде на новый телефон доступы к серверам потребуется ввести заново.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun checksumsSectionEn() = PharosGuideSection(
    id = "checksums_verification",
    title = "Checksums",
    summary = "File verification: compute SHA-256 and SHA-512 fingerprints locally to confirm integrity",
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
                "verify", "verification", "integrity", "corrupted", "tampered", "copy"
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
    title = "Контрольные суммы",
    summary = "Проверка файлов: локальный расчёт SHA-256 и SHA-512 для подтверждения целостности данных",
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
    title = "Remote",
    summary = "Remote storage security comparison: SFTP, FTPS, WebDAV HTTPS, SMB 2/3, and why plain FTP is disabled by default (standard edition only)",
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
                headers = listOf("Protocol", "Encryption & auth", "Default"),
                rows = listOf(
                    listOf("SFTP", "SSH; key or password + TOFU pin", "Recommended"),
                    listOf("FTPS", "Explicit/Implicit TLS; password + cert check", "Enabled"),
                    listOf("WebDAV HTTPS", "TLS; password + cert check", "Enabled"),
                    listOf("SMB 2/3", "Signing + encryption; account login", "Enabled"),
                    listOf("Plain FTP", "Unencrypted (cleartext)", "Disabled")
                ),
                caption = "Plain FTP requires explicit opt-in."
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
    title = "Удалённые",
    summary = "Сравнение безопасности удалённых хранилищ: SFTP, FTPS, WebDAV HTTPS, SMB 2/3 и обычный FTP (только версия standard)",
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
                headers = listOf("Протокол", "Шифрование и вход", "По умолчанию"),
                rows = listOf(
                    listOf("SFTP", "SSH; ключ/пароль + TOFU-пин", "Рекомендуется"),
                    listOf("FTPS", "Explicit/Implicit TLS; пароль + сертификат", "Включён"),
                    listOf("WebDAV HTTPS", "TLS; пароль + сертификат", "Включён"),
                    listOf("SMB 2/3", "Подпись + шифрование; учётная запись", "Включён"),
                    listOf("Обычный FTP", "Без шифрования (открытый текст)", "Отключён")
                ),
                caption = "Обычный FTP требует явного включения."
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
    title = "SSH keys",
    summary = "TOFU host-key guide: Ed25519 vs RSA-4096, public-only (.pub) export, and handling mismatch warnings",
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
                headers = listOf("Key type", "Characteristics", "Recommendation"),
                rows = listOf(
                    listOf("Ed25519", "Compact, very fast; modern OpenSSH & NAS", "Default choice"),
                    listOf("RSA-4096", "Larger, slower; older SSH servers without Ed25519", "Legacy servers only")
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
    title = "SSH-ключи",
    summary = "Проверка TOFU: Ed25519 и RSA-4096, экспорт только .pub и действия при смене ключа сервера",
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
                headers = listOf("Тип ключа", "Особенности", "Рекомендация"),
                rows = listOf(
                    listOf("Ed25519", "Компактный, быстрый; современные OpenSSH и NAS", "По умолчанию"),
                    listOf("RSA-4096", "Крупнее, медленнее; старые серверы без Ed25519", "Только для старых")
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
    title = "Privacy",
    summary = "Privacy, offline vs standard editions, zero telemetry, and local Network log",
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
                "Open Settings → Privacy & data → Network log to inspect outbound requests made by the app (such as release checks in the standard edition). " +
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
    title = "Приватность",
    summary = "Приватность, офлайн- и стандартная версии, отсутствие телеметрии и локальный журнал сети",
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
                "Откройте «Настройки» → «Приватность и данные» → «Журнал сети», чтобы просматривать исходящие запросы приложения (например, проверку релизов в стандартной версии). " +
                "Парольные фразы, SSH-ключи, содержимое файлов и учётные данные в журнал не попадают.",
            keywords = listOf(
                "телеметрия", "аналитика", "реклама", "трекеры", "без телеметрии",
                "журнал сети", "аудит", "запросы", "приватность", "локально"
            )
        )
    )
)
