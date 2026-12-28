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

internal const val HELP_TECHNICAL_DETAILS_SECTION_ID = "technical_details"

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

internal fun buildEnglishFilesGuideSections(): List<PharosGuideSection> = listOf(
    storageAndFoldersSectionEn(),
    arcaSafeOpeningSectionEn(),
    vaultsAndArchivesSectionEn(),
    networkStorageSectionEn(),
    checksumsSectionEn(),
    privacyAndEditionsSectionEn(),
    technicalDetailsSectionEn()
)

internal fun buildRussianFilesGuideSections(): List<PharosGuideSection> = listOf(
    storageAndFoldersSectionRu(),
    arcaSafeOpeningSectionRu(),
    vaultsAndArchivesSectionRu(),
    networkStorageSectionRu(),
    checksumsSectionRu(),
    privacyAndEditionsSectionRu(),
    technicalDetailsSectionRu()
)

private fun storageAndFoldersSectionEn() = PharosGuideSection(
    id = "storage_folders",
    title = "Files & storage",
    summary = "Phone storage, SD cards and USB drives, optional all-files access, tabs, Recents, and Trash",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "all_files_access_and_fallback",
            title = "All-files access, SD cards, and folder fallback",
            body = "PharosFiles can optionally request access to all files on your device so you can browse phone storage, SD cards, and connected USB (OTG) drives directly in one place. " +
                "If you prefer not to grant full access, the app still works gracefully: you can keep files in private app storage and link individual external folders through the Android system folder picker. " +
                "You can grant or revoke full access anytime in Android settings.",
            keywords = listOf(
                "permission", "all files", "storage", "phone storage", "sd card",
                "usb", "otg", "external folder", "folder picker", "app storage", "saf", "fallback"
            ),
            callout = PharosGuideCallout(
                title = "Your choice, no dead ends",
                body = "Declining all-files access never blocks the app — app storage, external folders added via the system picker, vaults, and archives remain available.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "tabs_recents_and_sorting",
            title = "Tabs, Recents, and browsing tools",
            body = "Open multiple folder tabs to jump between locations while copying, moving, renaming, or packing files. " +
                "Use Recents to find newly modified photos, videos, audio, documents, archives, or APK files grouped by date. " +
                "You can switch between list and grid layouts, toggle hidden dot-files, and sort by name, date, size, or type.",
            keywords = listOf(
                "files", "folders", "tabs", "recents", "photos", "videos", "audio", "documents",
                "apk", "copy", "move", "rename", "import", "grid", "list", "sort", "hidden"
            )
        ),
        PharosGuideItem(
            id = "trash_recovery",
            title = "Trash: restoring or permanently removing files",
            body = "Deleted items from Trash-enabled folders can be reviewed in Trash before they are gone for good. " +
                "Restore files back to their original folder with a tap, or empty Trash when you want to free up space permanently.",
            keywords = listOf(
                "trash", "bin", "delete", "restore", "recover", "empty trash", "permanent"
            ),
            callout = PharosGuideCallout(
                title = "Permanent deletion",
                body = "Emptying Trash or choosing permanent deletion removes files immediately and cannot be undone.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun storageAndFoldersSectionRu() = PharosGuideSection(
    id = "storage_folders",
    title = "Файлы и память",
    summary = "Память телефона, SD-карта и USB-накопители, доступ ко всем файлам, вкладки, «Недавние» и «Корзина»",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "all_files_access_and_fallback",
            title = "Доступ ко всем файлам, SD-карты и выбор папок",
            body = "PharosFiles может по вашему желанию запросить доступ ко всем файлам устройства, чтобы вы видели память телефона, SD-карту и подключённые USB-накопители (OTG) в одном месте. " +
                "Если отказаться от полного доступа, приложение продолжает спокойно работать: доступны память приложения и отдельные внешние папки, выбранные через системный диалог Android. " +
                "Выдать или отозвать доступ можно в любой момент в системных настройках.",
            keywords = listOf(
                "разрешение", "доступ ко всем файлам", "память телефона", "sd-карта",
                "usb", "otg", "флешка", "внешняя папка", "системный выбор", "память приложения", "saf"
            ),
            callout = PharosGuideCallout(
                title = "Полный контроль над доступом",
                body = "Отказ от доступа ко всем файлам не ограничивает запуск приложения — память приложения, вручную выбранные папки, хранилища и архивы остаются доступны.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "tabs_recents_and_sorting",
            title = "Вкладки, «Недавние» и просмотр папок",
            body = "Открывайте несколько вкладок, чтобы быстро переходить между папками при копировании, переносе, переименовании и упаковке файлов. " +
                "Раздел «Недавние» собирает недавно изменённые фото, видео, аудио, документы, архивы и APK с группировкой по датам. " +
                "Можно переключать список и сетку, показывать скрытые файлы с точкой в начале имени и сортировать по имени, дате, размеру или типу.",
            keywords = listOf(
                "файлы", "папки", "вкладки", "недавние", "фото", "видео", "аудио", "документы",
                "apk", "копирование", "перемещение", "переименование", "импорт", "сетка", "список", "сортировка", "скрытые"
            )
        ),
        PharosGuideItem(
            id = "trash_recovery",
            title = "Корзина: восстановление и окончательное удаление",
            body = "Удалённые файлы из поддерживаемых папок попадают в раздел «Корзина», где их можно проверить перед окончательным удалением. " +
                "Файлы легко вернуть в исходную папку одним нажатием или очистить «Корзину», чтобы освободить память навсегда.",
            keywords = listOf(
                "корзина", "удаление", "восстановить", "вернуть", "очистить корзину", "безвозвратно"
            ),
            callout = PharosGuideCallout(
                title = "Безвозвратное удаление",
                body = "Очистка «Корзины» и прямое удаление стирают файлы сразу без возможности восстановления.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun arcaSafeOpeningSectionEn() = PharosGuideSection(
    id = "arca_safe_opening",
    title = "Safe opening (Arca)",
    summary = "Opening unfamiliar files inside the isolated Arca viewer, installation via PharosSuite, and the optional switch",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "why_open_only_in_arca",
            title = "Why opening files through Arca protects your device",
            body = "Documents from outside sources — PDFs, images, office files, or archives — can trigger bugs in ordinary viewers. " +
                "By default, PharosFiles hands documents strictly to Arca, an isolated viewer with zero Android permissions and no internet access. " +
                "Before opening a file, PharosFiles also verifies Arca's official signing certificate so unofficial copies cannot intercept your documents.",
            keywords = listOf(
                "arca", "sandbox", "permissions", "zero permissions",
                "signature", "viewer", "pdf", "security", "safe opening"
            ),
            callout = PharosGuideCallout(
                title = "Contained by design",
                body = "Even if a file is malformed or hostile, it stays isolated inside Arca without access to your files, contacts, clipboard, or internet.",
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
    summary = "Просмотр незнакомых файлов в изолированном просмотрщике Arca, установка через PharosSuite и переключатель режима",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "why_open_only_in_arca",
            title = "Зачем открывать файлы через Arca",
            body = "Документы из внешних источников — PDF, изображения, офисные файлы и архивы — могут вызывать сбои и уязвимости в обычных просмотрщиках. " +
                "По умолчанию PharosFiles передаёт файлы только в Arca — изолированный просмотрщик без разрешений Android и без доступа к интернету. " +
                "Перед передачей файла PharosFiles проверяет официальную подпись приложения, чтобы сторонняя сборка не могла перехватить документ.",
            keywords = listOf(
                "arca", "песочница", "разрешения", "без разрешений",
                "подпись", "просмотрщик", "pdf", "безопасность"
            ),
            callout = PharosGuideCallout(
                title = "Изоляция по умолчанию",
                body = "Даже повреждённый или вредоносный файл остаётся внутри Arca и не получает доступа к вашим файлам, контактам, буферу обмена или сети.",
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
    title = "Vault & archives",
    summary = "Encrypted .phvault vaults, plain cipher choices, ZIP and TAR archives, and safe extraction",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "vault_formats",
            title = "Encrypted Vault (.phvault) vs ZIP and TAR",
            body = "Open the Vault tab (or select files and folders in Files) to pack items into an encrypted .phvault vault or an ordinary archive. " +
                "Files inside a .phvault vault are encrypted on your device and unlock only with your passphrase. " +
                "Use ZIP or TAR for ordinary unencrypted packaging and compatibility with other apps.",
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
            id = "vault_cipher_choices",
            title = "Choosing an encryption option",
            body = "When creating a .phvault vault, choose the protection level that fits your files. " +
                "Keys are derived from your passphrase directly on your device, and PharosFiles automatically detects the chosen cipher when you open the archive. " +
                "Full cryptographic details and version compatibility are listed in Technical details below.",
            keywords = listOf(
                "cipher", "algorithm", "aes", "kuznyechik", "gost", "cascade", "compatibility"
            ),
            table = PharosGuideTable(
                headers = listOf("Option", "Summary"),
                rows = listOf(
                    listOf("AES", "Standard, fastest — recommended for everyday archives"),
                    listOf("Kuznyechik", "GOST Russian standard — alternative national cipher"),
                    listOf("Cascade (AES + Kuznyechik)", "Both ciphers layered — stronger, slower, for high-value backups")
                )
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Large files, safe extraction, and forgotten passphrases",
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
    title = "Хранилище и архивы",
    summary = "Зашифрованные архивы .phvault, выбор шифра простыми словами, ZIP и TAR, безопасная распаковка",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "vault_formats",
            title = "Хранилище (.phvault), ZIP и TAR",
            body = "Откройте вкладку «Хранилище» (или выберите файлы и папки на вкладке «Файлы»), чтобы упаковать данные в зашифрованный сейф .phvault или обычный архив. " +
                "Файлы в .phvault шифруются на устройстве и открываются только по вашей парольной фразе. " +
                "Используйте ZIP или TAR для обычной упаковки без шифрования и совместимости с другими программами.",
            keywords = listOf(
                "хранилище", "сейф", "phvault", "архив", "zip", "tar", "шифрование",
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
            id = "vault_cipher_choices",
            title = "Выбор шифра для .phvault",
            body = "При создании архива .phvault можно выбрать один из трёх вариантов защиты. " +
                "Ключи формируются из вашей парольной фразы прямо на устройстве, а при открытии нужный шифр определяется автоматически. " +
                "Подробные криптографические параметры и совместимость версий вынесены в раздел «Технические подробности» ниже.",
            keywords = listOf(
                "шифр", "алгоритм", "aes", "кузнечик", "гост", "каскад", "совместимость"
            ),
            table = PharosGuideTable(
                headers = listOf("Вариант", "Коротко"),
                rows = listOf(
                    listOf("AES", "Стандарт, самый быстрый — подходит для большинства задач"),
                    listOf("Кузнечик", "Российский стандарт ГОСТ — альтернативный шифр"),
                    listOf("Каскад (AES + Кузнечик)", "Оба шифра сразу — надёжнее, медленнее, для самых важных копий")
                )
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Большие файлы, безопасная распаковка и забытый пароль",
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

private fun networkStorageSectionEn() = PharosGuideSection(
    id = "network_storage",
    title = "Network",
    summary = "Connect via SFTP, FTPS, WebDAV, SMB 2/3, or optional FTP, plus SSH keys and server verification (Standard edition)",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "network_protocol_table",
            title = "Network protocols (SFTP, FTPS, WebDAV, SMB, FTP)",
            body = "The Network section is available exclusively in the Standard edition. " +
                "The Offline edition removes all network permissions and hides Network completely. " +
                "Whenever possible, choose an encrypted protocol with certificate or server-key verification.",
            keywords = listOf(
                "network", "remote", "sftp", "ftps", "explicit", "implicit", "webdav", "https",
                "smb", "smb2", "smb3", "ftp", "plain ftp", "tls", "encrypted",
                "standard", "offline", "comparison", "security", "server", "nas"
            ),
            table = PharosGuideTable(
                headers = listOf("Protocol", "Protection", "Default"),
                rows = listOf(
                    listOf("SFTP", "Encrypted SSH; key or password + server key check", "Recommended"),
                    listOf("FTPS", "Encrypted TLS; password + certificate check", "Enabled"),
                    listOf("WebDAV (HTTPS)", "Encrypted TLS; password or token + certificate check", "Enabled"),
                    listOf("SMB 2/3", "Signed and encrypted share; account login", "Enabled"),
                    listOf("Plain FTP", "Unencrypted (cleartext)", "Disabled")
                ),
                caption = "Plain FTP requires explicit opt-in."
            ),
            callout = PharosGuideCallout(
                title = "Plain FTP warning",
                body = "Plain FTP sends usernames, passwords, and file contents without encryption. It stays disabled by default and should only be enabled temporarily on a fully trusted isolated network.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "network_ssh_and_credentials",
            title = "SSH keys, server verification, and saved passwords",
            body = "For SFTP key login, generate or import a key pair on your device (Ed25519 is fast and compact for modern servers; RSA-4096 is available for legacy servers). " +
                "Only the public key (.pub) is exported for your server's authorized_keys file — your private key stays protected inside encrypted app storage. " +
                "On your first connection to an SFTP server, PharosFiles saves its key fingerprint and blocks future sessions if the server later presents a different key. " +
                "Saved server passwords and SSH private keys are protected by device hardware encryption, excluded from system backups, and never written to app logs.",
            keywords = listOf(
                "ssh", "key", "ed25519", "rsa", "rsa-4096", "pub", "public key", "private key",
                "authorized_keys", "tofu", "fingerprint", "mismatch", "password", "credentials", "backup"
            ),
            callout = PharosGuideCallout(
                title = "Do not blindly replace a changed server key",
                body = "Never overwrite a saved server key just to dismiss a warning. First verify the new fingerprint directly on your server or through a trusted administrator, and update it only if it matches.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun networkStorageSectionRu() = PharosGuideSection(
    id = "network_storage",
    title = "Сеть",
    summary = "Подключение по SFTP, FTPS, WebDAV, SMB 2/3 и обычному FTP, SSH-ключи и проверка сервера (версия «Стандарт»)",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "network_protocol_table",
            title = "Сетевые протоколы (SFTP, FTPS, WebDAV, SMB, FTP)",
            body = "Раздел «Сеть» доступен только в версии «Стандарт». " +
                "Офлайн-версия полностью лишена сетевых разрешений и не показывает раздел «Сеть». " +
                "Всегда отдавайте предпочтение зашифрованным протоколам с проверкой сертификата или ключа сервера.",
            keywords = listOf(
                "сеть", "удалённые", "sftp", "ftps", "explicit", "implicit", "webdav", "https",
                "smb", "smb2", "smb3", "ftp", "обычный ftp", "tls", "шифрование",
                "standard", "offline", "сравнение", "безопасность", "сервер", "nas"
            ),
            table = PharosGuideTable(
                headers = listOf("Протокол", "Защита", "По умолчанию"),
                rows = listOf(
                    listOf("SFTP", "Шифрование SSH; ключ или пароль + проверка ключа сервера", "Рекомендуется"),
                    listOf("FTPS", "Шифрование TLS; пароль + проверка сертификата", "Включён"),
                    listOf("WebDAV (HTTPS)", "Шифрование TLS; пароль или токен + проверка сертификата", "Включён"),
                    listOf("SMB 2/3", "Подпись и шифрование сетевой папки; учётная запись", "Включён"),
                    listOf("Обычный FTP", "Без шифрования (открытый текст)", "Отключён")
                ),
                caption = "Обычный FTP требует явного включения."
            ),
            callout = PharosGuideCallout(
                title = "Предупреждение об обычном FTP",
                body = "Обычный FTP передаёт логин, пароль и содержимое файлов без шифрования. Он отключён по умолчанию — включайте его вручную только в полностью доверенной изолированной сети.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "network_ssh_and_credentials",
            title = "SSH-ключи, проверка сервера и хранение паролей",
            body = "Для входа по SFTP можно создать или импортировать пару ключей на устройстве (для современных серверов подходит Ed25519; для старых доступен RSA-4096). " +
                "Для экспорта предназначен только открытый ключ (.pub) — именно его добавляют в authorized_keys на сервере; закрытый ключ остаётся внутри защищённого хранилища телефона. " +
                "При первом подключении по SFTP PharosFiles запоминает отпечаток ключа сервера и блокирует вход, если позже сервер предъявит другой ключ. " +
                "Сохранённые пароли серверов и закрытые SSH-ключи защищены средствами устройства, не попадают в облачные копии Android и не записываются в журналы.",
            keywords = listOf(
                "ssh", "ключ", "ed25519", "rsa", "rsa-4096", "pub", "открытый ключ", "закрытый ключ",
                "authorized_keys", "tofu", "отпечаток", "несовпадение", "пароль", "учётные данные", "резервная копия"
            ),
            callout = PharosGuideCallout(
                title = "Не заменяйте ключ сервера вслепую",
                body = "Не перезаписывайте сохранённый ключ только ради того, чтобы убрать предупреждение. Сначала сверьте новый отпечаток напрямую на сервере или через доверенный канал связи, и обновляйте ключ лишь при полном совпадении.",
                tone = PharosCalloutTone.CAUTION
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

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy & editions",
    summary = "Offline vs Standard editions, zero telemetry, and the local Network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions_zero_telemetry",
            title = "Offline vs Standard edition",
            body = "The Offline edition removes internet access completely: Network connections and release checks do not exist there. " +
                "Phone storage, SD/OTG drives, external folders, Trash, encrypted .phvault vaults, ZIP/TAR archives, and SHA-256/SHA-512 checksums work identically in both editions. " +
                "The Standard edition adds optional Network connections and optional GitHub release checks.",
            keywords = listOf(
                "offline", "standard", "edition", "network", "internet",
                "updates", "releases", "privacy"
            )
        ),
        PharosGuideItem(
            id = "network_log_and_no_telemetry",
            title = "Zero telemetry & Network log",
            body = "PharosFiles contains zero analytics, zero ads, zero trackers, and zero background profiling. " +
                "Open Settings → Privacy & network → Network audit log to inspect outbound requests made by the app (such as release checks in the Standard edition). " +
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
    title = "Приватность и издания",
    summary = "Отличия версий «Офлайн» и «Стандарт», отсутствие слежки и локальный журнал сети",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "editions_zero_telemetry",
            title = "Версии «Офлайн» и «Стандарт»",
            body = "Офлайн-версия полностью лишена доступа к интернету: в ней отсутствуют сетевые подключения и проверка обновлений. " +
                "Память телефона, SD-карты и USB-накопители, внешние папки, «Корзина», зашифрованные архивы .phvault, ZIP/TAR и контрольные суммы SHA-256/SHA-512 работают одинаково в обеих версиях. " +
                "Версия «Стандарт» добавляет раздел «Сеть» и необязательную проверку обновлений на GitHub.",
            keywords = listOf(
                "офлайн", "стандарт", "стандартная", "offline", "standard", "версия", "сеть",
                "интернет", "обновления", "релизы", "приватность"
            )
        ),
        PharosGuideItem(
            id = "network_log_and_no_telemetry",
            title = "Без телеметрии и журнал сети",
            body = "В PharosFiles нет аналитики, рекламы, трекеров и скрытого сбора данных. " +
                "Откройте «Настройки» → «Приватность и сеть» → «Журнал сетевых запросов», чтобы просматривать исходящие запросы приложения (например, проверку релизов в версии «Стандарт»). " +
                "Парольные фразы, SSH-ключи, содержимое файлов и учётные данные в журнал не попадают.",
            keywords = listOf(
                "телеметрия", "аналитика", "реклама", "трекеры", "без телеметрии",
                "журнал сети", "аудит", "запросы", "приватность", "локально"
            )
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "Optional cryptographic specs, Android Keystore, storage containment, and Arca verification",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Vault cryptography & version compatibility",
            body = "The AES option uses hardware-accelerated AES-256-GCM authenticated encryption and remains backward-compatible with v2.0.0 and older .phvault archives. " +
                "Kuznyechik uses the 256-bit GOST R 34.12-2015 block cipher in CTR mode with HMAC-SHA256 authentication. " +
                "Cascade derives two independent keys from your passphrase and layers inner Kuznyechik with HMAC-SHA256 inside outer AES-256-GCM. " +
                "Kuznyechik and Cascade archives open in this version and newer; key derivation runs strictly on-device.",
            keywords = listOf(
                "aes-256-gcm", "kuznyechik", "gost", "34.12-2015", "ctr", "hmac", "sha256",
                "cascade", "v2.0.0", "cryptography", "spec"
            )
        ),
        PharosGuideItem(
            id = "tech_keystore_and_tofu",
            title = "Android Keystore & SSH host-key pinning",
            body = "Saved server passwords and SSH private keys are encrypted with a non-exportable AES-256-GCM key managed by Android Keystore before being saved to private app storage. " +
                "Android Auto Backup and automatic device transfers are disabled in the manifest, so saved credentials stay bound to this device and must be re-entered on a new phone. " +
                "SFTP connections enforce Trust On First Use (TOFU) host-key pinning.",
            keywords = listOf(
                "keystore", "android keystore", "allowBackup", "tofu", "pinning", "ssh", "sftp"
            )
        ),
        PharosGuideItem(
            id = "tech_storage_and_arca",
            title = "Storage boundaries & Arca viewer verification",
            body = "When optional all-files access is granted, PharosFiles validates canonical file paths against each active storage root, blocks symlink escapes, and prevents deleting or renaming root directories. " +
                "When declined, access remains scoped to private app storage and user-selected Storage Access Framework (SAF) folders. " +
                "Arca renders untrusted files with Safe Rust inside a zero-import WebAssembly sandbox, and PharosFiles verifies its signing certificate digest before sharing temporary file URIs.",
            keywords = listOf(
                "saf", "canonical", "symlink", "containment", "wasm", "webassembly", "rust", "certificate"
            )
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "Параметры шифрования, Android Keystore, границы хранилищ и проверка подписи Arca",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Криптография .phvault и совместимость версий",
            body = "Вариант AES использует аппаратно ускоренное шифрование AES-256-GCM с проверкой подлинности и сохраняет обратную совместимость с архивами .phvault версии v2.0.0 и старше. " +
                "«Кузнечик» применяет 256-битный блочный шифр ГОСТ Р 34.12-2015 в режиме CTR с проверкой целостности HMAC-SHA256. " +
                "«Каскад» выводит из парольной фразы два независимых ключа и применяет два слоя: внутри «Кузнечик» с HMAC-SHA256, снаружи AES-256-GCM. " +
                "Архивы «Кузнечик» и «Каскад» открываются в этой и более новых версиях; выработка ключей выполняется только на устройстве.",
            keywords = listOf(
                "aes-256-gcm", "кузнечик", "гост", "34.12-2015", "ctr", "hmac", "sha256",
                "каскад", "v2.0.0", "криптография", "спецификация"
            )
        ),
        PharosGuideItem(
            id = "tech_keystore_and_tofu",
            title = "Android Keystore и фиксация ключей SSH",
            body = "Сохранённые пароли серверов и закрытые SSH-ключи шифруются неизвлекаемым ключом AES-256-GCM из Android Keystore перед записью в закрытое хранилище приложения. " +
                "Автоматическое резервное копирование и перенос данных Android отключены в манифесте, поэтому учётные данные привязаны к текущему устройству и на новом телефоне вводятся заново. " +
                "Подключения SFTP используют фиксацию ключа сервера при первом подключении (TOFU).",
            keywords = listOf(
                "keystore", "android keystore", "allowBackup", "tofu", "фиксация", "ssh", "sftp"
            )
        ),
        PharosGuideItem(
            id = "tech_storage_and_arca",
            title = "Границы хранилищ и проверка просмотрщика Arca",
            body = "При выданном доступе ко всем файлам PharosFiles проверяет канонические пути внутри каждого активного корня, блокирует выход через символические ссылки и запрещает удаление или переименование корневых папок. " +
                "Без полного доступа работа ограничена памятью приложения и папками, выбранными через Storage Access Framework (SAF). " +
                "Arca обрабатывает файлы парсерами на Safe Rust внутри песочницы WebAssembly без импортов, а PharosFiles сверяет отпечаток сертификата подписи перед передачей временной ссылки на файл.",
            keywords = listOf(
                "saf", "канонический путь", "символические ссылки", "изоляция", "wasm", "webassembly", "rust", "сертификат"
            )
        )
    )
)
