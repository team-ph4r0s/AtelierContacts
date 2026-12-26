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

private fun buildEnglishGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    cleanupSectionEn(),
    birthdaysSectionEn(),
    transferHubSectionEn(),
    privacySectionEn()
)

private fun buildRussianGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    cleanupSectionRu(),
    birthdaysSectionRu(),
    transferHubSectionRu(),
    privacySectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started & search",
    summary = "Permissions, smart search, and local-only blocking",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "permissions",
            title = "Contacts access",
            body = "PharosContacts reads and organizes the contacts stored in your device address book. " +
                "If only view access is available, the app switches to read-only mode until editing permission is granted.",
            keywords = listOf("permission", "read-only", "access", "account", "filter")
        ),
        PharosGuideItem(
            id = "search",
            title = "Layout-insensitive & transliteration search",
            body = "Search covers names, phone numbers, emails, and groups. " +
                "You can type a query in the wrong keyboard layout (for example, Russian words typed on an English keyboard) " +
                "or in transliteration (Latin and Cyrillic) and still find matching contacts.",
            keywords = listOf("search", "keyboard", "layout", "translit", "transliteration", "cyrillic", "latin", "phone")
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
    title = "Начало работы и поиск",
    summary = "Доступ к контактам, умный поиск и блокировка",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "permissions",
            title = "Доступ к контактам",
            body = "PharosContacts работает напрямую с адресной книгой вашего устройства. " +
                "Если доступ на изменение не выдан, приложение открывается в режиме просмотра.",
            keywords = listOf("разрешение", "доступ", "просмотр", "аккаунт", "фильтр")
        ),
        PharosGuideItem(
            id = "search",
            title = "Поиск без смены раскладки и транслит",
            body = "Поиск ищет по именам, телефонам, почте и группам. " +
                "Он понимает запросы в неправильной раскладке клавиатуры (например, кириллицу на английской раскладке) " +
                "и транслитерацию между латиницей и кириллицей.",
            keywords = listOf("поиск", "раскладка", "транслит", "латиница", "кириллица", "телефон")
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
    title = "Cleanup, duplicates, Trash & Undo",
    summary = "Tidy up records safely and know what can be restored",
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
            title = "Duplicate detection & merge preview",
            body = "Potential duplicates are grouped by identical phone numbers, matching phone suffixes, shared email addresses, " +
                "or similar names. You always see a merge preview and choose the primary name before combining records.",
            keywords = listOf("duplicate", "merge", "preview", "combine")
        ),
        PharosGuideItem(
            id = "trash_undo",
            title = "30-day Trash & Undo history",
            body = "Deleted contacts move to Trash inside the app and stay there for 30 days before automatic expiry. " +
                "Recent edits, merges, and cleanup changes are recorded in local Undo history (up to 100 entries).",
            keywords = listOf("trash", "restore", "undo", "history", "30 days", "delete", "permanent"),
            callout = PharosGuideCallout(
                title = "Honest limits of Undo",
                body = "Undo works while the app keeps the saved snapshot in its local history. " +
                    "If history is cleared, older entries rotate out, or you permanently empty Trash, the action cannot be undone.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun cleanupSectionRu() = PharosGuideSection(
    id = "cleanup_trash_undo",
    title = "Очистка, дубликаты, корзина и отмена",
    summary = "Безопасное наведение порядка и правила восстановления",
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
            title = "Поиск дубликатов и предпросмотр",
            body = "Возможные дубликаты группируются по полному номеру, совпадению окончания номера, почте или похожему имени. " +
                "Перед объединением вы видите итоговую карточку и выбираете основное имя.",
            keywords = listOf("дубли", "дубликаты", "объединение", "слияние", "предпросмотр")
        ),
        PharosGuideItem(
            id = "trash_undo",
            title = "Корзина на 30 дней и история отмен",
            body = "Удалённые контакты попадают в корзину внутри приложения и хранятся там 30 дней до автоматического удаления. " +
                "Недавние правки, слияния и очистка сохраняются в локальной истории отмен (до 100 записей).",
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
    title = "Birthdays & calendar sync",
    summary = "Upcoming reminders, dynamic age, and time-zone-safe dates",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "upcoming_age",
            title = "Grouping & dynamic age",
            body = "Upcoming birthdays are grouped into Today, This week, This month, and Later. " +
                "When a birth year is saved, the turning age is calculated dynamically for the next birthday date. " +
                "February 29 is shown on February 28 in non-leap years.",
            keywords = listOf("birthday", "age", "leap", "upcoming", "date")
        ),
        PharosGuideItem(
            id = "calendar_sync",
            title = "Calendar sync (UTC all-day)",
            body = "Calendar sync writes yearly all-day events anchored in UTC so birthdays never drift by a day " +
                "when you travel across time zones. Syncing again updates existing PharosContacts birthday events instead of duplicating them.",
            keywords = listOf("calendar", "sync", "utc", "all-day", "timezone", "yearly")
        )
    )
)

private fun birthdaysSectionRu() = PharosGuideSection(
    id = "birthdays",
    title = "Дни рождения и календарь",
    summary = "Ближайшие даты, расчёт возраста и защита от сдвига часовых поясов",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "upcoming_age",
            title = "Группировка и возраст",
            body = "Даты делятся на «Сегодня», «На этой неделе», «В этом месяце» и «Позже». " +
                "Если указан год рождения, возраст рассчитывается автоматически для ближайшего дня рождения. " +
                "29 февраля в невисокосные годы переносится на 28 февраля.",
            keywords = listOf("день рождения", "возраст", "високосный", "дата")
        ),
        PharosGuideItem(
            id = "calendar_sync",
            title = "Синхронизация с календарём (весь день в UTC)",
            body = "События создаются как ежегодные на весь день в часовом поясе UTC, поэтому дата не сдвигается " +
                "при смене часового пояса. Повторная синхронизация обновляет уже созданные события, не плодя дубликаты.",
            keywords = listOf("календарь", "синхронизация", "utc", "часовой пояс", "ежегодно")
        )
    )
)

private fun transferHubSectionEn() = PharosGuideSection(
    id = "transfer_hub",
    title = "Transfer Hub & backups",
    summary = "Compare SIM, .vcf, .phvault, and local folder sync",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "transfer_comparison",
            title = "Choosing the right format",
            body = "Open Settings -> Import, export & backups to move contacts or create a backup.",
            keywords = listOf("transfer", "import", "export", "sim", "vcf", "vcard", "phvault", "vault", "backup", "folder", "sync"),
            table = PharosGuideTable(
                headers = listOf("Method", "What's included", "Encryption", "Best for"),
                rows = listOf(
                    listOf(
                        "SIM card",
                        "Basic names and numbers only",
                        "None (carrier SIM storage)",
                        "Moving numbers from an older phone"
                    ),
                    listOf(
                        ".vcf (vCard)",
                        "Full contact cards: names, phones, emails, birthdays, addresses, notes",
                        "None (plain text file)",
                        "Sharing or moving to other apps and devices"
                    ),
                    listOf(
                        ".phvault backup",
                        "Full backup archive of your address book",
                        "Passphrase-encrypted on this device",
                        "Private long-term backups and safe storage"
                    ),
                    listOf(
                        "Local folder sync",
                        "Encrypted backup file in a folder you pick on this device",
                        "Passphrase-encrypted on this device",
                        "Keeping an up-to-date backup without cloud accounts"
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Keep your passphrase safe",
                body = "Encrypted .phvault backups and folder sync files cannot be opened without your passphrase. " +
                    "PharosContacts does not store or recover it.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun transferHubSectionRu() = PharosGuideSection(
    id = "transfer_hub",
    title = "Перенос данных и копии",
    summary = "Сравнение SIM-карты, .vcf, .phvault и локальной папки",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "transfer_comparison",
            title = "Какой способ выбрать",
            body = "Откройте «Настройки» -> «Импорт, экспорт и копии», чтобы перенести контакты или сделать резервную копию.",
            keywords = listOf("перенос", "импорт", "экспорт", "sim", "vcf", "vcard", "phvault", "архив", "копия", "папка", "синхронизация"),
            table = PharosGuideTable(
                headers = listOf("Способ", "Что переносится", "Шифрование", "Для чего подходит"),
                rows = listOf(
                    listOf(
                        "SIM-карта",
                        "Только базовые имена и номера",
                        "Нет (память SIM)",
                        "Перенос номеров со старого телефона"
                    ),
                    listOf(
                        ".vcf (vCard)",
                        "Полные карточки: имена, номера, почта, даты рождения, адреса, заметки",
                        "Нет (обычный текстовый файл)",
                        "Передача в другие приложения и устройства"
                    ),
                    listOf(
                        "Архив .phvault",
                        "Полная резервная копия адресной книги",
                        "Шифруется вашей парольной фразой на устройстве",
                        "Приватное хранение резервных копий"
                    ),
                    listOf(
                        "Локальная папка",
                        "Зашифрованный файл в выбранной папке на устройстве",
                        "Шифруется вашей парольной фразой на устройстве",
                        "Регулярные копии без облачных аккаунтов"
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Сохраните парольную фразу",
                body = "Зашифрованный архив .phvault и файлы синхронизации невозможно открыть без вашей парольной фразы. " +
                    "Приложение не хранит и не восстанавливает её.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun privacySectionEn() = PharosGuideSection(
    id = "privacy",
    title = "Privacy & zero telemetry",
    summary = "No analytics, no ads, and verifiable network behavior",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "No tracking or ads",
            body = "PharosContacts has no analytics, no ad SDKs, no crash-reporting trackers, and no background data collection. " +
                "Your contacts remain on your device unless you explicitly export or share them.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "local")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Offline edition vs Standard edition",
            body = "The offline edition has zero network access and disables cloud sync entirely. " +
                "You can still import and export .vcf files, create encrypted .phvault backups, and sync with a local folder on your device.",
            keywords = listOf("offline", "standard", "network", "internet", "edition", "cloud")
        ),
        PharosGuideItem(
            id = "network_log",
            title = "Network log",
            body = "Open Settings -> Network log to inspect outbound network requests recorded by the app. " +
                "Entries never include passwords, tokens, or contact contents.",
            keywords = listOf("network", "log", "audit", "requests", "transparency")
        )
    )
)

private fun privacySectionRu() = PharosGuideSection(
    id = "privacy",
    title = "Приватность и отсутствие телеметрии",
    summary = "Без аналитики, рекламы и скрытой передачи данных",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без трекеров и рекламы",
            body = "В PharosContacts нет аналитики, рекламных модулей, телеметрии и скрытого сбора данных. " +
                "Контакты остаются на вашем устройстве, пока вы сами не экспортируете их или не поделитесь ими.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "локально")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Офлайн-версия и стандартная версия",
            body = "Офлайн-версия полностью лишена доступа к сети и отключает облачную синхронизацию. " +
                "При этом доступны импорт и экспорт .vcf, зашифрованные архивы .phvault и синхронизация с локальной папкой.",
            keywords = listOf("офлайн", "стандартная", "сеть", "интернет", "сборка", "облако")
        ),
        PharosGuideItem(
            id = "network_log",
            title = "Журнал сети",
            body = "В разделе «Настройки» -> «Журнал сети» можно проверить исходящие запросы приложения. " +
                "В журнале не сохраняются пароли, ключи и содержимое контактов.",
            keywords = listOf("журнал", "сеть", "запросы", "прозрачность", "проверка")
        )
    )
)
