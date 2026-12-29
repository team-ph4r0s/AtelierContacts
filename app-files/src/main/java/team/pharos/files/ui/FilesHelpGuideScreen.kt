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
    title = "Vaults & archives",
    summary = "Live encrypted vaults, fingerprint unlock, optional system file picker access, legacy .phvault archives, ZIP and TAR",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "live_vaults",
            title = "Live encrypted vaults",
            body = "Open the Vault tab to create a live encrypted vault on your device (similar to Cryptomator). " +
                "Unlock it with your password or fingerprint to browse folders and add, edit, rename, move, or preview files directly inside — file names and contents stay encrypted on disk without unpacking the entire vault. " +
                "Open vaults lock automatically when the screen turns off or after your chosen Auto-lock timeout (1, 5, 15, or 30 minutes, or Manual), clearing keys from memory immediately. " +
                "You can also tap «Lock all» or change a vault's password anytime in Vault settings.",
            keywords = listOf(
                "vault", "live vault", "cryptomator", "encrypted", "password", "fingerprint",
                "biometric", "unlock", "lock", "auto-lock", "timeout", "screen off",
                "preview", "rename", "edit", "add files", "change password"
            )
        ),
        PharosGuideItem(
            id = "vault_system_picker",
            title = "Opening vault files from other apps",
            body = "If you want other apps (such as a document editor, reader, or gallery) to open or save files in a vault, open Vault settings and turn on «Show in system file picker». " +
                "While the vault is unlocked, it appears in the Android system file picker so you can read or save files straight into encrypted storage without creating unencrypted copies on your phone. " +
                "While the vault is locked, zero file names or contents are visible to other apps — they only see that the vault is locked until you unlock it in PharosFiles.",
            keywords = listOf(
                "system file picker", "file picker", "other apps", "open", "save",
                "show in system file picker", "locked", "unlocked", "vault settings", "share"
            ),
            callout = PharosGuideCallout(
                title = "Hidden while locked",
                body = "System file picker access is off by default for every vault. Even when enabled, a locked vault reveals zero file names, folder counts, or contents until you unlock it yourself.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "vault_formats",
            title = "Legacy .phvault archives, ZIP, and TAR",
            body = "Live vaults are the recommended way to keep private files you open regularly. " +
                "Existing .phvault encrypted archives remain fully supported: you can still inspect their contents, extract them, or migrate an archive straight into a new live vault from the Vault tab (your original .phvault file stays untouched). " +
                "Use ZIP or TAR for ordinary unencrypted packaging and compatibility with other apps.",
            keywords = listOf(
                "phvault", "legacy", "migrate", "migration", "import", "archive", "zip", "tar",
                "encrypt", "passphrase", "extract", "inspect", "compress", "backup"
            ),
            table = PharosGuideTable(
                headers = listOf("Format", "Encrypted", "Best for"),
                rows = listOf(
                    listOf("Live vault", "Yes (password / fingerprint)", "Everyday private files; edit, preview, optional system picker"),
                    listOf(".phvault archive", "Yes (passphrase)", "Legacy single-file backups; inspect, extract, or migrate to a live vault"),
                    listOf("ZIP", "No", "Everyday sharing; inspect anytime"),
                    listOf("TAR", "No", "Folder structure, no compression; inspect anytime")
                )
            )
        ),
        PharosGuideItem(
            id = "vault_cipher_choices",
            title = "Choosing an encryption option",
            body = "When creating a live vault or .phvault archive, choose the protection level that fits your files. " +
                "Keys are derived from your password directly on your device, and PharosFiles automatically detects the chosen cipher when you open a vault or archive. " +
                "Full cryptographic details and version compatibility are listed in Technical details below.",
            keywords = listOf(
                "cipher", "algorithm", "aes", "aes-256", "kuznyechik", "gost", "cascade", "compatibility"
            ),
            table = PharosGuideTable(
                headers = listOf("Option", "Summary"),
                rows = listOf(
                    listOf("AES-256", "Standard, fastest — recommended for everyday vaults and archives"),
                    listOf("GOST Kuznyechik", "Russian standard — alternative national cipher"),
                    listOf("Cascade (AES + Kuznyechik)", "Both ciphers layered — stronger, slower, for high-value data")
                )
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Large files, safe extraction, and forgotten passwords",
            body = "Vault files and archives are processed as streams directly on disk instead of loading everything into memory, which keeps large files responsive. " +
                "During archive extraction, PharosFiles rejects entries that attempt to write outside the destination folder or expand beyond safe size limits.",
            keywords = listOf(
                "streaming", "large files", "memory", "safe extraction",
                "path traversal", "limit", "password", "passphrase", "forgot", "recovery"
            ),
            callout = PharosGuideCallout(
                title = "Forgotten passwords cannot be recovered",
                body = "PharosFiles never stores or sends your vault or .phvault password and has no reset mechanism. Keep a backup copy of your password somewhere safe.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun vaultsAndArchivesSectionRu() = PharosGuideSection(
    id = "vaults_archives",
    title = "Хранилище и архивы",
    summary = "Зашифрованные живые сейфы, вход по отпечатку, доступ из системного выбора файлов, старые архивы .phvault, ZIP и TAR",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "live_vaults",
            title = "Зашифрованные живые сейфы",
            body = "Откройте вкладку «Хранилище», чтобы создать на устройстве зашифрованный сейф (по принципу Cryptomator). " +
                "Открывайте сейф по паролю или отпечатку пальца и работайте с файлами прямо внутри — добавляйте, редактируйте, переименовывайте, перемещайте и просматривайте их без распаковки всего сейфа. " +
                "Имена файлов и их содержимое хранятся на диске в зашифрованном виде. " +
                "Сейф автоматически блокируется при выключении экрана или после выбранного времени бездействия («Автоблокировка»: 1, 5, 15, 30 минут или «Вручную»), сразу очищая ключи из памяти. " +
                "В любой момент можно нажать «Заблокировать все» или сменить пароль в разделе «Настройки сейфа».",
            keywords = listOf(
                "хранилище", "сейф", "живой сейф", "cryptomator", "шифрование", "пароль",
                "отпечаток", "биометрия", "открыть", "заблокировать", "автоблокировка",
                "таймаут", "экран", "просмотр", "переименовать", "редактировать",
                "добавить файлы", "сменить пароль"
            )
        ),
        PharosGuideItem(
            id = "vault_system_picker",
            title = "Доступ к файлам сейфа из других приложений",
            body = "Чтобы открывать или сохранять файлы сейфа прямо из других программ (редакторов, читалок, галереи), включите переключатель «Показывать в системном выборе файлов» в разделе «Настройки сейфа». " +
                "Пока сейф открыт, он появляется в системном окне выбора файлов Android — другие приложения могут читать и сохранять файлы напрямую в зашифрованное хранилище без создания незашифрованных копий на телефоне. " +
                "Когда сейф заблокирован, другие приложения не видят ни одного имени файла и ни байта содержимого — они видят лишь статус блокировки, пока вы не откроете сейф в PharosFiles.",
            keywords = listOf(
                "системный выбор файлов", "выбор файлов", "другие приложения", "открыть",
                "сохранить", "показывать в системном выборе файлов", "заблокирован",
                "открыт", "настройки сейфа", "доступ"
            ),
            callout = PharosGuideCallout(
                title = "Скрыто при блокировке",
                body = "Показ в системном выборе файлов выключен по умолчанию для каждого сейфа. Даже если опция включена, заблокированный сейф не раскрывает ни имён файлов, ни количества папок, ни содержимого, пока вы сами его не откроете.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "vault_formats",
            title = "Старые архивы .phvault, ZIP и TAR",
            body = "Для регулярной работы с личными документами лучше подходят живые сейфы. " +
                "Существующие зашифрованные архивы .phvault по-прежнему полностью поддерживаются: во вкладке «Хранилище» их можно просматривать, распаковывать или перенести прямо в новый живой сейф (исходный файл .phvault при этом останется нетронутым). " +
                "Форматы ZIP и TAR предназначены для обычной упаковки без шифрования и совместимости с другими программами.",
            keywords = listOf(
                "phvault", "старый архив", "перенести", "миграция", "импорт", "архив",
                "zip", "tar", "шифрование", "парольная фраза", "распаковка", "просмотр", "копия"
            ),
            table = PharosGuideTable(
                headers = listOf("Формат", "Шифрование", "Для чего подходит"),
                rows = listOf(
                    listOf("Живой сейф", "Да (пароль / отпечаток)", "Повседневные личные файлы; просмотр, правка, системный выбор"),
                    listOf("Архив .phvault", "Да (пароль)", "Старые одиночные копии; просмотр, распаковка или перенос в сейф"),
                    listOf("ZIP", "Нет", "Обмен между устройствами; просмотр всегда"),
                    listOf("TAR", "Нет", "Структура папок без сжатия; просмотр всегда")
                )
            )
        ),
        PharosGuideItem(
            id = "vault_cipher_choices",
            title = "Выбор шифра",
            body = "При создании живого сейфа или архива .phvault можно выбрать один из трёх вариантов защиты. " +
                "Ключи формируются из вашего пароля прямо на устройстве, а при открытии нужный шифр определяется автоматически. " +
                "Подробные криптографические параметры и совместимость версий вынесены в раздел «Технические подробности» ниже.",
            keywords = listOf(
                "шифр", "алгоритм", "aes", "aes-256", "кузнечик", "гост", "каскад", "совместимость"
            ),
            table = PharosGuideTable(
                headers = listOf("Вариант", "Коротко"),
                rows = listOf(
                    listOf("AES-256", "Стандарт, самый быстрый — подходит для большинства задач"),
                    listOf("ГОСТ Кузнечик", "Российский стандарт — альтернативный шифр"),
                    listOf("Каскад (AES + Кузнечик)", "Оба шифра сразу — надёжнее, медленнее, для самых важных данных")
                )
            )
        ),
        PharosGuideItem(
            id = "streaming_safety",
            title = "Большие файлы, безопасная распаковка и забытый пароль",
            body = "Файлы в сейфах и архивы обрабатываются потоком прямо с диска без загрузки всего содержимого в память, поэтому большие файлы не замедляют устройство. " +
                "При распаковке архивов PharosFiles блокирует записи, пытающиеся выйти за пределы целевой папки или превысить безопасные лимиты размера.",
            keywords = listOf(
                "потоковая", "большие файлы", "память", "безопасная распаковка",
                "выход за пределы", "лимит", "пароль", "парольная фраза", "забыл пароль", "восстановление"
            ),
            callout = PharosGuideCallout(
                title = "Забытый пароль нельзя восстановить",
                body = "PharosFiles не хранит и не передаёт пароли от сейфов и архивов .phvault и не имеет кнопки сброса. Сохраните резервную копию пароля в надёжном месте.",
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
                "Phone storage, SD/OTG drives, external folders, Trash, live encrypted vaults, .phvault and ZIP/TAR archives, and SHA-256/SHA-512 checksums work identically in both editions. " +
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
                "Память телефона, SD-карты и USB-накопители, внешние папки, «Корзина», зашифрованные сейфы, архивы .phvault, ZIP/TAR и контрольные суммы SHA-256/SHA-512 работают одинаково в обеих версиях. " +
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
    summary = "Optional cryptographic specs, live vault DocumentsProvider, Android Keystore, storage containment, and Arca verification",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Vault cryptography & version compatibility",
            body = "Live vaults wrap a per-vault master key in vault.pharos.json with PBKDF2-HMAC-SHA256 and AES-256-GCM, store encrypted directories in a sharded layout, and write encrypted file streams in the chunked authenticated PHRK02 format. " +
                "The AES-256 option uses hardware-accelerated AES-256-GCM authenticated encryption and keeps legacy .phvault archives backward-compatible with v2.0.0 and older. " +
                "Kuznyechik uses the 256-bit GOST R 34.12-2015 block cipher in CTR mode with HMAC-SHA256 authentication. " +
                "Cascade derives two independent keys and layers inner Kuznyechik with HMAC-SHA256 inside outer AES-256-GCM. " +
                "Optional fingerprint unlock wraps the vault master key with a hardware-backed Android Keystore key gated by biometrics; locking wipes in-memory key handles immediately.",
            keywords = listOf(
                "phrk02", "vault.pharos.json", "pbkdf2", "aes-256-gcm", "kuznyechik", "gost",
                "34.12-2015", "ctr", "hmac", "sha256", "cascade", "v2.0.0", "biometric",
                "cryptography", "spec"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_documents_provider",
            title = "System file picker integration (DocumentsProvider)",
            body = "Vaults with «Show in system file picker» enabled are published through an Android DocumentsProvider guarded by android.permission.MANAGE_DOCUMENTS so only the system file picker can bind it. " +
                "Locked vaults return no child entries and expose zero file names or metadata. " +
                "When unlocked, reads and writes stream directly through reliable OS pipes without creating plaintext temporary files on disk, and locking or updating a vault immediately refreshes system picker roots.",
            keywords = listOf(
                "documentsprovider", "manage_documents", "saf", "system file picker",
                "pipe", "streaming", "zero plaintext", "roots"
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
    summary = "Параметры шифрования, DocumentsProvider для сейфов, Android Keystore, границы хранилищ и проверка подписи Arca",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_vault_crypto",
            title = "Криптография сейфов, .phvault и совместимость",
            body = "Живые сейфы защищают мастер-ключ в файле vault.pharos.json с помощью PBKDF2-HMAC-SHA256 и AES-256-GCM, раскладывают зашифрованные каталоги по шардированным папкам и хранят файлы в потоковом аутентифицированном формате PHRK02. " +
                "Вариант AES-256 использует аппаратно ускоренное шифрование AES-256-GCM с проверкой подлинности и сохраняет обратную совместимость старых архивов .phvault с версией v2.0.0 и старше. " +
                "«Кузнечик» применяет 256-битный блочный шифр ГОСТ Р 34.12-2015 в режиме CTR с проверкой целостности HMAC-SHA256. " +
                "«Каскад» выводит два независимых ключа и применяет два слоя: внутри «Кузнечик» с HMAC-SHA256, снаружи AES-256-GCM. " +
                "При включённом входе по отпечатку мастер-ключ сейфа защищён аппаратным ключом Android Keystore с требованием биометрии; блокировка немедленно затирает ключи в памяти.",
            keywords = listOf(
                "phrk02", "vault.pharos.json", "pbkdf2", "aes-256-gcm", "кузнечик", "гост",
                "34.12-2015", "ctr", "hmac", "sha256", "каскад", "v2.0.0", "биометрия",
                "криптография", "спецификация"
            )
        ),
        PharosGuideItem(
            id = "tech_vault_documents_provider",
            title = "Интеграция с системным выбором файлов (DocumentsProvider)",
            body = "Сейфы с включённым параметром «Показывать в системном выборе файлов» публикуются через системный Android DocumentsProvider, защищённый разрешением android.permission.MANAGE_DOCUMENTS — подключиться к нему может только системный выбор файлов. " +
                "Заблокированный сейф не возвращает дочерних элементов и не раскрывает ни имён файлов, ни метаданных. " +
                "Пока сейф открыт, чтение и запись идут потоком через системные каналы без сохранения расшифрованных временных файлов на диск, а блокировка или изменение настроек сразу обновляет список корней в системном выборе.",
            keywords = listOf(
                "documentsprovider", "manage_documents", "saf", "системный выбор файлов",
                "поток", "без временных файлов", "корни"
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
