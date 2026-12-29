package team.pharos.contacts.ui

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
fun ContactsHelpGuideScreen(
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
        if (isRu) buildRussianGuideSections() else buildEnglishGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosContacts",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    cleanupSectionEn(),
    birthdaysSectionEn(),
    transferHubSectionEn(),
    privacySectionEn()
)

internal fun buildRussianGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    cleanupSectionRu(),
    birthdaysSectionRu(),
    transferHubSectionRu(),
    privacySectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Contacts access, smart search, live updates, quick actions, and local blocking",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "permissions",
            title = "Contacts access & live updates",
            body = "PharosContacts works directly with the address book on your device and refreshes automatically " +
                "whenever contacts change in another app. If only view access is available, the app opens in " +
                "read-only mode until editing permission is granted.",
            keywords = listOf("permission", "read-only", "access", "account", "filter", "live", "updates", "refresh")
        ),
        PharosGuideItem(
            id = "search",
            title = "Smart search: keypad digits, +7 and 8, layout & transliteration",
            body = "Search covers names, phone numbers, organizations, emails, and groups. " +
                "Type digits to find phone numbers or match contact names by phone keypad letters in both Latin and Cyrillic. " +
                "Russian numbers match across +7 and 8 prefixes automatically — searching 8999 finds +7 999 numbers, " +
                "and +799 finds 8 (999) numbers. Search also understands the wrong keyboard layout and Latin-Cyrillic transliteration.",
            keywords = listOf(
                "search", "t9", "keypad", "digits", "+7", "8", "keyboard",
                "layout", "translit", "transliteration", "cyrillic", "latin", "phone"
            )
        ),
        PharosGuideItem(
            id = "quick_actions_and_scroll",
            title = "Fast scrolling & one-tap contact actions",
            body = "Drag along the alphabet index rail on the right edge to jump smoothly through large contact lists. " +
                "Open any card for one-tap Call, Message, Note, and QR code actions, or share the contact " +
                "as a contacts file (.vcf) or plain text from the top-right menu.",
            keywords = listOf("scroll", "alphabet", "call", "sms", "message", "note", "qr", "share", "vcf")
        ),
        PharosGuideItem(
            id = "local_blocking",
            title = "Local-only blocking",
            body = "When you block a contact, its numbers are added to a private local list inside PharosContacts.",
            keywords = listOf("block", "blocked", "spam", "calls", "sms", "local"),
            callout = PharosGuideCallout(
                title = "App-only mark",
                body = "Local blocking only marks the contact inside this app. " +
                    "It does not block incoming calls or SMS in Android's phone or messaging apps.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Доступ к контактам, умный поиск, автообновление, быстрые действия и блокировка",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "permissions",
            title = "Доступ к контактам и автообновление",
            body = "PharosContacts работает напрямую с адресной книгой устройства и автоматически обновляет список " +
                "при изменениях в других приложениях. Если доступ на изменение не выдан, приложение открывается " +
                "в режиме просмотра.",
            keywords = listOf("разрешение", "доступ", "просмотр", "аккаунт", "фильтр", "обновление", "автообновление")
        ),
        PharosGuideItem(
            id = "search",
            title = "Умный поиск: цифры, +7 и 8, раскладка и транслит",
            body = "Поиск охватывает имена, номера телефонов, организации, почту и группы. " +
                "Вводите цифры, чтобы искать как по номеру, так и по буквам имени с телефонной клавиатуры " +
                "на русском и английском языках. Российские номера находятся одинаково через +7 и 8: " +
                "запрос 8999 найдёт номер +7 999, а +799 подойдёт к 8 (999). " +
                "Поиск также понимает неверную раскладку клавиатуры и транслитерацию между латиницей и кириллицей.",
            keywords = listOf(
                "поиск", "t9", "т9", "цифры", "+7", "8", "раскладка",
                "транслит", "латиница", "кириллица", "телефон"
            )
        ),
        PharosGuideItem(
            id = "quick_actions_and_scroll",
            title = "Быстрая прокрутка и действия в одно касание",
            body = "Проведите по алфавитной полосе у правого края экрана, чтобы быстро перейти к нужной букве " +
                "в большом списке. В карточке контакта доступны быстрые кнопки «Позвонить», «Сообщение», «Заметка» " +
                "и «QR-код», а в верхнем меню можно отправить контакт как файл контактов (.vcf) или текст.",
            keywords = listOf("прокрутка", "алфавит", "звонок", "смс", "сообщение", "заметка", "qr", "поделиться", "vcf")
        ),
        PharosGuideItem(
            id = "local_blocking",
            title = "Блокировка только в приложении",
            body = "Заблокированный номер сохраняется в локальном списке внутри PharosContacts.",
            keywords = listOf("блокировка", "заблокирован", "спам", "звонки", "смс", "локально"),
            callout = PharosGuideCallout(
                title = "Без системной блокировки",
                body = "Эта отметка работает только внутри приложения и не блокирует входящие звонки или SMS в системе.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun cleanupSectionEn() = PharosGuideSection(
    id = "cleanup_trash_undo",
    title = "Cleanup",
    summary = "Duplicates merge with preview and undo, 30-day trash, and safe record tidying",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "hygiene",
            title = "Cleanup suggestions",
            body = "The Cleanup tab flags phone numbers that can be formatted consistently, " +
                "names with extra spaces or casing issues, and incomplete cards missing both a phone number and an email address.",
            keywords = listOf("cleanup", "hygiene", "format", "phone", "name", "incomplete")
        ),
        PharosGuideItem(
            id = "duplicates",
            title = "Duplicate merge with preview & undo",
            body = "Potential duplicates are grouped by identical phone numbers, matching phone suffixes, shared email addresses, " +
                "or similar names. Before combining records, you review the merge preview showing every kept phone number, " +
                "email, and primary name. Original cards are saved to Undo history automatically so nothing is lost.",
            keywords = listOf("duplicate", "duplicates", "merge", "preview", "combine", "undo", "snapshot")
        ),
        PharosGuideItem(
            id = "trash_undo",
            title = "30-day trash & undo history",
            body = "Deleted contacts move to Trash inside the app and stay there for 30 days before automatic expiry. " +
                "Recent edits, merges, and cleanup changes are recorded in local Undo history (up to 100 entries) " +
                "so you can step back in one tap.",
            keywords = listOf("trash", "restore", "undo", "history", "30 days", "delete", "permanent"),
            callout = PharosGuideCallout(
                title = "Limits of undo",
                body = "Undo works while the app keeps the saved snapshot in its local history. " +
                    "If history is cleared, older entries rotate out, or you permanently empty Trash, the action cannot be undone.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun cleanupSectionRu() = PharosGuideSection(
    id = "cleanup_trash_undo",
    title = "Очистка",
    summary = "Объединение дубликатов с отменой, корзина на 30 дней и порядок в карточках",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "hygiene",
            title = "Подсказки по очистке",
            body = "Вкладка «Очистка» находит номера с разным форматированием, имена с лишними пробелами или регистром " +
                "и неполные карточки без телефона и почты.",
            keywords = listOf("очистка", "формат", "номер", "телефон", "имя", "неполные")
        ),
        PharosGuideItem(
            id = "duplicates",
            title = "Объединение дубликатов с предпросмотром и отменой",
            body = "Возможные дубликаты группируются по полному номеру, совпадению окончания номера, почте или похожему имени. " +
                "Перед объединением вы видите итоговую карточку со всеми сохраняемыми номерами, адресами и основным именем. " +
                "Исходные контакты автоматически сохраняются в истории отмен, чтобы ничего не пропало.",
            keywords = listOf("дубли", "дубликаты", "объединение", "слияние", "предпросмотр", "отмена", "снимок")
        ),
        PharosGuideItem(
            id = "trash_undo",
            title = "Корзина на 30 дней и история отмен",
            body = "Удалённые контакты попадают в корзину внутри приложения и хранятся там 30 дней до автоматического удаления. " +
                "Недавние правки, объединения и очистка сохраняются в локальной истории отмен (до 100 записей) — " +
                "изменение можно вернуть в одно касание.",
            keywords = listOf("корзина", "восстановить", "отмена", "история", "30 дней", "удалить"),
            callout = PharosGuideCallout(
                title = "Ограничения отмены",
                body = "Отмена работает, пока приложение хранит снимок изменения в локальной истории. " +
                    "После очистки корзины или вытеснения старых записей отменить действие нельзя.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun birthdaysSectionEn() = PharosGuideSection(
    id = "birthdays",
    title = "Birthdays",
    summary = "Upcoming groups, quick actions, dynamic age, and time-zone-safe calendar sync",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "upcoming_age",
            title = "Grouping, quick actions & dynamic age",
            body = "Upcoming birthdays are grouped into Today, Upcoming, and Later with clear countdown labels " +
                "and one-tap Call, Message, Contact, and Add to calendar actions. When a birth year is saved, the turning age " +
                "is calculated automatically for the next birthday date. February 29 is shown on February 28 in non-leap years.",
            keywords = listOf("birthday", "birthdays", "age", "leap", "upcoming", "date", "call", "sms")
        ),
        PharosGuideItem(
            id = "calendar_sync",
            title = "Calendar sync without date drift",
            body = "Calendar sync writes yearly all-day events anchored in UTC so birthdays never shift by a day " +
                "when you travel across time zones. Syncing again updates existing PharosContacts birthday events " +
                "instead of creating duplicates.",
            keywords = listOf("calendar", "sync", "utc", "all-day", "timezone", "yearly")
        )
    )
)

private fun birthdaysSectionRu() = PharosGuideSection(
    id = "birthdays",
    title = "Дни рождения",
    summary = "Ближайшие даты, быстрые действия, возраст и календарь без сдвига дат",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "upcoming_age",
            title = "Группировка, быстрые действия и возраст",
            body = "Даты рождения делятся на «Сегодня», «Ближайшие» и «Позже» с обратным отсчётом " +
                "и быстрыми кнопками звонка, сообщения, открытия карточки и добавления в календарь. Если указан год рождения, " +
                "возраст рассчитывается автоматически к ближайшей дате. 29 февраля в невисокосные годы показывается 28 февраля.",
            keywords = listOf("день рождения", "дни рождения", "возраст", "високосный", "дата", "звонок", "смс")
        ),
        PharosGuideItem(
            id = "calendar_sync",
            title = "Синхронизация с календарём без сдвига дат",
            body = "События создаются как ежегодные на весь день с привязкой к всемирному времени (UTC), " +
                "поэтому дата не смещается при перелётах и смене часового пояса. Повторная синхронизация " +
                "обновляет уже созданные события, не плодя дубликаты.",
            keywords = listOf("календарь", "синхронизация", "utc", "часовой пояс", "ежегодно")
        )
    )
)

private fun transferHubSectionEn() = PharosGuideSection(
    id = "transfer_hub",
    title = "Transfer hub",
    summary = "One screen for SIM import, contacts files (.vcf), encrypted backups (.phvault), and cloud or folder sync",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "transfer_comparison",
            title = "Everything in one Transfer hub",
            body = "Open Settings → Import, export & backups to reach every transfer option in one place: " +
                "import numbers from a SIM card, import or export a contacts file (.vcf), save or restore " +
                "an encrypted .phvault backup, or configure local folder and cloud sync.",
            keywords = listOf(
                "transfer", "hub", "import", "export", "sim", "vcf", "contacts file",
                "phvault", "vault", "backup", "folder", "cloud", "sync",
                "google drive", "yandex", "proton", "webdav"
            ),
            table = PharosGuideTable(
                headers = listOf("Method", "What's included", "Protection", "Best for"),
                rows = listOf(
                    listOf(
                        "SIM card",
                        "Basic names and phone numbers with duplicate check",
                        "None (carrier SIM storage)",
                        "Copying numbers from a SIM card or older phone"
                    ),
                    listOf(
                        "Contacts file (.vcf)",
                        "Full contact cards: names, phones, emails, birthdays, addresses, notes",
                        "None (plain text file)",
                        "Sharing or moving contacts to other apps and devices"
                    ),
                    listOf(
                        "Encrypted backup (.phvault)",
                        "Full backup archive of your address book",
                        "Passphrase-encrypted on this device (AES-256, GOST Kuznyechik, or Cascade)",
                        "Private long-term backups and safe storage"
                    ),
                    listOf(
                        "Folder & cloud sync",
                        "Encrypted backup in a chosen device folder, Google Drive, Yandex Disk, Proton Drive folder, or WebDAV",
                        "Passphrase-encrypted before leaving this device",
                        "Keeping an up-to-date backup across devices or offline folders"
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Keep your passphrase safe",
                body = "Encrypted .phvault backups and sync files cannot be opened without your passphrase. " +
                    "PharosContacts never stores or recovers it.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun transferHubSectionRu() = PharosGuideSection(
    id = "transfer_hub",
    title = "Перенос и копии",
    summary = "Всё в одном месте: SIM-карта, файл контактов (.vcf), зашифрованная копия (.phvault) и синхронизация",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "transfer_comparison",
            title = "Единый раздел переноса и резервных копий",
            body = "Откройте «Настройки» → «Импорт, экспорт и копии», чтобы на одном экране импортировать номера " +
                "с SIM-карты, перенести файл контактов (.vcf), создать или восстановить зашифрованную копию (.phvault) " +
                "и настроить синхронизацию с папкой или облаком.",
            keywords = listOf(
                "перенос", "импорт", "экспорт", "sim", "vcf", "файл контактов",
                "phvault", "архив", "копия", "папка", "облако", "синхронизация",
                "google", "яндекс", "proton", "webdav"
            ),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что переносится", "Защита", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "SIM-карта",
                        "Базовые имена и номера с проверкой уже сохранённых контактов",
                        "Нет (память SIM-карты)",
                        "Перенос номеров с SIM-карты или старого телефона"
                    ),
                    listOf(
                        "Файл контактов (.vcf)",
                        "Полные карточки: имена, номера, почта, дни рождения, адреса, заметки",
                        "Нет (обычный текстовый файл)",
                        "Передача в другие приложения и на другие устройства"
                    ),
                    listOf(
                        "Зашифрованная копия (.phvault)",
                        "Полный архив вашей адресной книги",
                        "Шифруется вашей парольной фразой на устройстве (AES-256, ГОСТ Кузнечик или каскад)",
                        "Приватное долгосрочное хранение резервных копий"
                    ),
                    listOf(
                        "Папка и облачная синхронизация",
                        "Зашифрованная копия в выбранной папке на устройстве, в Google Диске, Яндекс Диске, папке Proton Drive или через WebDAV",
                        "Шифруется вашей парольной фразой до отправки",
                        "Регулярное резервирование между устройствами или в локальной папке"
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Сохраните парольную фразу",
                body = "Зашифрованную копию (.phvault) и файлы синхронизации невозможно открыть без вашей парольной фразы. " +
                    "Приложение не хранит и не восстанавливает её.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun privacySectionEn() = PharosGuideSection(
    id = "privacy",
    title = "Privacy",
    summary = "No tracking or ads, screen protection, Arca & suite privacy, offline edition, and network log",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "No tracking or ads",
            body = "PharosContacts has no analytics, no ad trackers, no crash-reporting trackers, and no background data collection. " +
                "Your contacts remain on your device unless you explicitly export, share, or sync them.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "local")
        ),
        PharosGuideItem(
            id = "arca_and_privacy_controls",
            title = "Screen protection, Arca & safe file viewing",
            body = "Turn on Screen protection under Settings → Data and privacy to block screenshots and hide your contacts list " +
                "in the recent apps switcher. Across the Pharos suite, companion viewer Arca opens files and attachments " +
                "in a strict permission-free environment with zero internet access, and PharosFiles lets you browse saved " +
                "backups and contacts files (.vcf) privately on your device.",
            keywords = listOf("screen", "protection", "screenshot", "recents", "arca", "viewer", "files", "privacy", "sandbox")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Offline edition vs standard edition",
            body = "The offline edition has zero network access and disables cloud sync and update checks completely. " +
                "SIM import, contacts files (.vcf), encrypted .phvault backups, and local folder sync work in both editions.",
            keywords = listOf("offline", "standard", "network", "internet", "edition", "cloud")
        ),
        PharosGuideItem(
            id = "network_log",
            title = "Network log",
            body = "Open Settings → Data and privacy → Network log to inspect outbound network requests recorded by the app. " +
                "Entries never include passwords, keys, or contact contents.",
            keywords = listOf("network", "log", "audit", "requests", "transparency")
        )
    )
)

private fun privacySectionRu() = PharosGuideSection(
    id = "privacy",
    title = "Приватность",
    summary = "Без трекеров, защита экрана, Arca, офлайн-версия и журнал сети",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без трекеров и рекламы",
            body = "В PharosContacts нет аналитики, рекламных модулей, телеметрии и скрытого сбора данных. " +
                "Контакты остаются на вашем устройстве, пока вы сами не экспортируете, не отправите или не синхронизируете их.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "локально")
        ),
        PharosGuideItem(
            id = "arca_and_privacy_controls",
            title = "Защита экрана, Arca и безопасный просмотр файлов",
            body = "Включите «Защиту от скриншотов» в разделе «Настройки» → «Данные и приватность», чтобы запретить снимки экрана " +
                "и скрыть список контактов в меню недавних приложений. В линейке Pharos просмотрщик Arca открывает файлы и вложения " +
                "в изолированной среде без разрешений и доступа к сети, а PharosFiles позволяет приватно просматривать сохранённые " +
                "копии и файлы контактов (.vcf) на устройстве.",
            keywords = listOf("экран", "скриншот", "защита", "недавние", "arca", "арка", "просмотрщик", "файлы", "приватность")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Офлайн-версия и стандартная версия",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает облачную синхронизацию и проверку обновлений. " +
                "Импорт с SIM-карты, файлы контактов (.vcf), зашифрованные копии (.phvault) и локальная папка работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "сеть", "интернет", "сборка", "облако")
        ),
        PharosGuideItem(
            id = "network_log",
            title = "Журнал сети",
            body = "В разделе «Настройки» → «Данные и приватность» → «Журнал сети» можно проверить исходящие запросы приложения. " +
                "В журнале не сохраняются пароли, ключи и содержимое контактов.",
            keywords = listOf("журнал", "сеть", "запросы", "прозрачность", "проверка")
        )
    )
)
