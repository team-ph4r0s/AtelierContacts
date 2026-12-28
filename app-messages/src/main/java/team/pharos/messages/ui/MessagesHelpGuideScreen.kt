package team.pharos.messages.ui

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
fun MessagesHelpGuideScreen(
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
        if (isRu) buildRussianMessagesGuideSections() else buildEnglishMessagesGuideSections()
    }

    PharosHelpGuideScreen(
        title = if (isRu) "Справка и руководство" else "Help & guide",
        subtitle = "PharosMessages",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishMessagesGuideSections(): List<PharosGuideSection> = listOf(
    defaultSmsRoleSectionEn(),
    mmsAttachmentsAndArcaSectionEn(),
    dualSimAndSegmentsSectionEn(),
    otpAndLockScreenSectionEn(),
    spamRulesAndQuarantineSectionEn(),
    safeLinkInspectionSectionEn(),
    encryptedBackupsAndSyncSectionEn(),
    privacyAndEditionsSectionEn(),
    technicalDetailsSectionEn()
)

internal fun buildRussianMessagesGuideSections(): List<PharosGuideSection> = listOf(
    defaultSmsRoleSectionRu(),
    mmsAttachmentsAndArcaSectionRu(),
    dualSimAndSegmentsSectionRu(),
    otpAndLockScreenSectionRu(),
    spamRulesAndQuarantineSectionRu(),
    safeLinkInspectionSectionRu(),
    encryptedBackupsAndSyncSectionRu(),
    privacyAndEditionsSectionRu(),
    technicalDetailsSectionRu()
)

private fun defaultSmsRoleSectionEn() = PharosGuideSection(
    id = "default_sms_role",
    title = "Default SMS app",
    summary = "What works right away and what needs PharosMessages set as default",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "before_vs_after_role",
            title = "Before and after setting PharosMessages as default",
            body = "Android allows only the default SMS app to send, receive, and delete messages. " +
                "Before switching, you can still browse existing conversations, search locally, check links, " +
                "copy verification codes, and save encrypted backups.",
            keywords = listOf(
                "default", "sms", "role", "read-only", "permissions", "send", "receive", "delete"
            ),
            table = PharosGuideTable(
                caption = "Capabilities by mode",
                headers = listOf("Feature", "Mode required"),
                rows = listOf(
                    listOf("Browse conversations & search", "Read-only & default"),
                    listOf("Copy verification codes & check links", "Read-only & default"),
                    listOf("Export .phvault backups", "Read-only & default"),
                    listOf("Send & receive SMS/MMS", "Default SMS only"),
                    listOf("Mark read & delete threads", "Default SMS only"),
                    listOf("Filter incoming spam into Quarantine", "Default SMS only")
                )
            )
        )
    )
)

private fun defaultSmsRoleSectionRu() = PharosGuideSection(
    id = "default_sms_role",
    title = "Основное приложение SMS",
    summary = "Что работает сразу, а что доступно после назначения основным",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "before_vs_after_role",
            title = "До и после назначения основным приложением",
            body = "Android разрешает отправку, приём и удаление SMS только приложению по умолчанию. " +
                "До переключения можно просматривать существующие чаты, искать по истории, проверять ссылки, " +
                "копировать коды подтверждения и сохранять зашифрованные резервные копии.",
            keywords = listOf(
                "по умолчанию", "основное", "sms", "роль", "чтение", "просмотр", "разрешения", "отправка", "приём", "удаление"
            ),
            table = PharosGuideTable(
                caption = "Возможности в зависимости от режима",
                headers = listOf("Функция", "Нужный режим"),
                rows = listOf(
                    listOf("Просмотр чатов и поиск", "Чтение и основное"),
                    listOf("Коды подтверждения и проверка ссылок", "Чтение и основное"),
                    listOf("Экспорт копий .phvault", "Чтение и основное"),
                    listOf("Отправка и приём SMS/MMS", "Только основное"),
                    listOf("Отметка прочитанных и удаление", "Только основное"),
                    listOf("Перенос входящего спама в карантин", "Только основное")
                )
            )
        )
    )
)

private fun mmsAttachmentsAndArcaSectionEn() = PharosGuideSection(
    id = "mms_attachments_arca",
    title = "Attachments & Arca",
    summary = "Dedicated inbox, safe attachment opening through Arca, and optional basic check",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dedicated_inbox_exclusivity",
            title = "Dedicated SMS/MMS inbox",
            body = "Setting PharosMessages as your default SMS app ensures incoming SMS and MMS messages arrive only here, " +
                "keeping conversations, codes, and filtered spam in one local place. Attachments are never opened automatically inside chats.",
            keywords = listOf("mms", "dedicated", "inbox", "exclusive", "default", "sms", "attachments")
        ),
        PharosGuideItem(
            id = "arca_attachment_handoff",
            title = "Opening attachments through Arca",
            body = "By default, attachments open only through Arca so unfamiliar files are never handled directly inside Messages. " +
                "Arca opens files in an isolated viewer with no permissions. " +
                "Before opening a file, Messages checks that Arca was installed from PharosSuite and blocks unofficial copies. " +
                "Install or update Arca through PharosSuite.",
            keywords = listOf("arca", "attachments", "viewer", "PharosSuite", "install", "reinstall"),
            callout = PharosGuideCallout(
                title = "Security boundary",
                body = "Opening attachments separately sharply reduces risk inside Messages, though no app can guarantee full protection from Android system flaws.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "guest_basic_check",
            title = "Optional basic attachment check",
            body = "If you turn off \"Open attachments only in Arca\" in Settings, without Arca, attachments get a basic check in an isolated mode. " +
                "It checks for disguised file names and mismatched file types, shows plain text safely, and re-saves standard photos without hidden camera metadata. " +
                "Documents, PDFs, archives, and suspicious files never open inside Messages — use Arca for them.",
            keywords = listOf("basic check", "guest", "photos", "pdf", "office", "archive", "blocked")
        )
    )
)

private fun mmsAttachmentsAndArcaSectionRu() = PharosGuideSection(
    id = "mms_attachments_arca",
    title = "Вложения и Arca",
    summary = "Отдельные входящие, безопасное открытие вложений в Arca и базовая проверка",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dedicated_inbox_exclusivity",
            title = "Отдельные входящие SMS и MMS",
            body = "Когда PharosMessages назначен основным SMS-приложением, входящие SMS и MMS приходят только сюда — " +
                "переписки, коды и карантин остаются в одном локальном приложении. Вложения никогда не открываются автоматически в чате.",
            keywords = listOf("mms", "входящие", "отдельное", "по умолчанию", "sms", "вложения")
        ),
        PharosGuideItem(
            id = "arca_attachment_handoff",
            title = "Открытие вложений через Arca",
            body = "По умолчанию все вложения открываются только через Arca, чтобы незнакомые файлы не обрабатывались прямо внутри Сообщений. " +
                "Arca открывает файлы в изолированном просмотрщике без разрешений. " +
                "Перед передачей файла Сообщения проверяют, что Arca установлена из PharosSuite, и блокируют неофициальные копии. " +
                "Устанавливайте и обновляйте Arca через PharosSuite.",
            keywords = listOf("arca", "вложения", "просмотрщик", "PharosSuite", "установка", "переустановка"),
            callout = PharosGuideCallout(
                title = "Границы защиты",
                body = "Отдельное открытие вложений заметно снижает риск внутри Сообщений, но ни одно приложение не гарантирует полной защиты от уязвимостей самой системы Android.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "guest_basic_check",
            title = "Необязательная базовая проверка",
            body = "Если отключить «Открывать вложения только через Arca» в настройках, без Arca вложения проходят упрощённую проверку в отдельном изолированном режиме. " +
                "Она проверяет подмену имени и несоответствие формата, безопасно показывает обычный текст и пересохраняет фотографии без скрытых метаданных. " +
                "Документы, PDF, архивы и подозрительные файлы внутри Сообщений не открываются — для них нужна Arca.",
            keywords = listOf("базовая проверка", "гостевой", "фото", "pdf", "документы", "архив", "блокировка")
        )
    )
)

private fun dualSimAndSegmentsSectionEn() = PharosGuideSection(
    id = "dual_sim_segments",
    title = "SIM & SMS length",
    summary = "Choosing a SIM card and how letters affect SMS message parts",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dual_sim_choice",
            title = "Picking a SIM card",
            body = "On dual-SIM devices, you can select the outgoing SIM right in the message composer before sending. " +
                "Your chosen SIM is remembered while composing and shown per message in the conversation.",
            keywords = listOf("sim", "dual sim", "slot", "carrier", "send")
        ),
        PharosGuideItem(
            id = "segment_limits",
            title = "How SMS length is counted",
            body = "Mobile carriers split long SMS messages into multiple parts depending on the characters you use. " +
                "Plain Latin text fits more characters per part; a single Cyrillic letter or special symbol switches the message to a shorter limit.",
            keywords = listOf("gsm", "gsm-7", "ucs-2", "segments", "160", "153", "70", "67", "length", "cyrillic"),
            table = PharosGuideTable(
                caption = "Character limits per SMS part",
                headers = listOf("Text type", "1 SMS / per part"),
                rows = listOf(
                    listOf("Standard Latin (GSM-7)", "160 / 153 characters"),
                    listOf("Cyrillic & special symbols (UCS-2)", "70 / 67 characters")
                )
            )
        )
    )
)

private fun dualSimAndSegmentsSectionRu() = PharosGuideSection(
    id = "dual_sim_segments",
    title = "SIM и длина SMS",
    summary = "Выбор SIM-карты и как алфавит влияет на количество частей SMS",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dual_sim_choice",
            title = "Выбор SIM для отправки",
            body = "На устройствах с двумя SIM-картами можно выбрать нужную SIM прямо в поле ввода перед отправкой сообщения. " +
                "Выбранная SIM отображается в чате и при создании нового сообщения.",
            keywords = listOf("sim", "две сим", "слот", "оператор", "отправка")
        ),
        PharosGuideItem(
            id = "segment_limits",
            title = "Как считается длина SMS",
            body = "Операторы делят длинные SMS на несколько частей в зависимости от символов в тексте. " +
                "В латинице в одно сообщение помещается больше символов, но даже одна буква кириллицы или спецсимвол уменьшает лимит для всего текста.",
            keywords = listOf("gsm", "gsm-7", "ucs-2", "сегменты", "160", "153", "70", "67", "длина", "кириллица"),
            table = PharosGuideTable(
                caption = "Лимиты символов для частей SMS",
                headers = listOf("Тип текста", "1 SMS / часть"),
                rows = listOf(
                    listOf("Обычная латиница (GSM-7)", "160 / 153 символа"),
                    listOf("Кириллица и спецсимволы (UCS-2)", "70 / 67 символов")
                )
            )
        )
    )
)

private fun otpAndLockScreenSectionEn() = PharosGuideSection(
    id = "otp_lock_screen",
    title = "Codes & lock screen",
    summary = "One-tap verification codes, hidden lock-screen previews, and private clipboard",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "otp_extraction",
            title = "Quick one-tap code copy",
            body = "Verification codes are found locally on your device for both English and Russian messages without sending text anywhere. " +
                "On Android 13 and newer, copied codes are marked as sensitive so the system clipboard hides previews and clears them automatically.",
            keywords = listOf("code", "verification", "clipboard", "sensitive", "2fa", "pin")
        ),
        PharosGuideItem(
            id = "lock_screen_redaction",
            title = "Hidden content on the lock screen",
            body = "Sender names, message text, and verification codes are always hidden while the screen is locked. " +
                "Notifications show only a generic alert until you unlock your device.",
            keywords = listOf("lock screen", "notification", "hidden", "preview", "privacy"),
            callout = PharosGuideCallout(
                title = "Always active",
                body = "Lock-screen hiding cannot be turned off by mistake, keeping codes and senders private whenever the phone is locked.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun otpAndLockScreenSectionRu() = PharosGuideSection(
    id = "otp_lock_screen",
    title = "Коды и блокировка",
    summary = "Копирование кодов в одно нажатие, скрытие уведомлений и защита буфера обмена",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "otp_extraction",
            title = "Быстрое копирование кода",
            body = "Коды подтверждения распознаются локально на устройстве без отправки текста наружу (поддерживаются русские и английские сообщения). " +
                "На Android 13 и выше скопированный код помечается как конфиденциальный — система скрывает его в превью буфера обмена.",
            keywords = listOf("код", "подтверждение", "буфер обмена", "2fa", "пин")
        ),
        PharosGuideItem(
            id = "lock_screen_redaction",
            title = "Скрытие содержимого на экране блокировки",
            body = "На заблокированном экране не видно отправителя, текста сообщения и одноразовых кодов. " +
                "Уведомление показывает только общее предупреждение до разблокировки телефона.",
            keywords = listOf("экран блокировки", "уведомления", "скрытие", "превью", "приватность"),
            callout = PharosGuideCallout(
                title = "Включено постоянно",
                body = "Защиту уведомлений на экране блокировки нельзя случайно отключить — коды и отправители всегда скрыты до разблокировки.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun spamRulesAndQuarantineSectionEn() = PharosGuideSection(
    id = "spam_quarantine",
    title = "Spam filters",
    summary = "Local rules by number, number prefix, or word, with allow rules taking priority",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "rule_types_priority",
            title = "Rule types & priority",
            body = "Filter rules run entirely offline on your device. You can match a specific number or sender, " +
                "the start of a number (number prefix), or a word inside the message text. " +
                "Russian numbers in +7, 8, and 10-digit formats are matched automatically. " +
                "Allow rules take priority over matching block rules, regardless of when they were added.",
            keywords = listOf("spam", "filter", "block", "allow", "number", "prefix", "word", "priority", "rules")
        ),
        PharosGuideItem(
            id = "quarantine_restore",
            title = "Restoring from Quarantine",
            body = "Blocked incoming messages are kept in Quarantine on the Blocked tab instead of being deleted right away. " +
                "You can review any quarantined message, restore it to your conversations, or delete it permanently.",
            keywords = listOf("quarantine", "restore", "blocked", "recover", "delete")
        )
    )
)

private fun spamRulesAndQuarantineSectionRu() = PharosGuideSection(
    id = "spam_quarantine",
    title = "Спам-фильтры",
    summary = "Локальные правила по номеру, началу номера или слову в тексте",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "rule_types_priority",
            title = "Типы правил и приоритет",
            body = "Фильтрация выполняется полностью на устройстве. Можно задать правило по номеру или отправителю, " +
                "по началу номера или по слову в тексте сообщения. " +
                "Российские номера в форматах +7, 8 и 10 цифр распознаются автоматически. " +
                "Разрешающие правила имеют приоритет над блокирующими независимо от порядка создания.",
            keywords = listOf("спам", "фильтр", "блок", "разрешить", "номер", "начало номера", "слово", "приоритет", "правила")
        ),
        PharosGuideItem(
            id = "quarantine_restore",
            title = "Восстановление из карантина",
            body = "Заблокированные входящие сообщения помещаются в локальный карантин на вкладке «Спам», а не удаляются сразу. " +
                "Вы можете просмотреть их, восстановить обратно в чаты или удалить окончательно.",
            keywords = listOf("карантин", "восстановление", "спам", "удаление")
        )
    )
)

private fun safeLinkInspectionSectionEn() = PharosGuideSection(
    id = "safe_links",
    title = "Safe links",
    summary = "Offline link checks before opening, with no automatic previews",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "link_warning_flags",
            title = "What PharosMessages checks locally",
            body = "Links in messages are checked right on your device before you open them — with no background network requests " +
                "and no automatic link previews. Warnings highlight common scam patterns:",
            keywords = listOf("link", "url", "phishing", "scam", "shortener", "http", "mixed alphabets", "spoofing"),
            table = PharosGuideTable(
                caption = "Local link warnings",
                headers = listOf("Warning", "What it means"),
                rows = listOf(
                    listOf("Look-alike address", "Uses hidden encoded characters that may imitate a familiar site"),
                    listOf("Numeric address", "Points directly to an IP address instead of a website name"),
                    listOf("Shortened link", "Uses a link shortener (such as bit.ly, clck.ru, vk.cc) that hides the final site"),
                    listOf("Unencrypted link", "Uses plain http:// instead of a secure https:// connection"),
                    listOf("Mixed alphabets", "Mixes letters from different alphabets (for example Latin and Cyrillic)"),
                    listOf("Disguised address (@)", "Contains @ before the real site name, which can hide the true destination")
                )
            )
        )
    )
)

private fun safeLinkInspectionSectionRu() = PharosGuideSection(
    id = "safe_links",
    title = "Ссылки",
    summary = "Проверка ссылок офлайн до перехода и без скрытой загрузки превью",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "link_warning_flags",
            title = "Какие признаки проверяются локально",
            body = "Ссылки в сообщениях проверяются прямо на устройстве до перехода — без фоновых запросов в сеть " +
                "и без автоматической загрузки превью. Приложение предупреждает о частых признаках фишинга:",
            keywords = listOf("ссылка", "url", "фишинг", "мошенники", "сокращатель", "http", "смешанный алфавит", "подмена"),
            table = PharosGuideTable(
                caption = "Предупреждения при проверке ссылок",
                headers = listOf("Признак", "Что означает"),
                rows = listOf(
                    listOf("Похожий адрес", "Использует скрытую кодировку символов, маскируясь под знакомый сайт"),
                    listOf("Числовой адрес", "Ведёт напрямую на IP-адрес вместо обычного имени сайта"),
                    listOf("Сокращённая ссылка", "Использует сервис перенаправления (bit.ly, clck.ru, vk.cc и др.), скрывая конечный адрес"),
                    listOf("Незащищённая ссылка", "Использует обычный http:// вместо защищённого https://"),
                    listOf("Смешанный алфавит", "Смешивает буквы разных алфавитов (например, латиницу и кириллицу)"),
                    listOf("Маскировка через @", "Содержит @ перед настоящим сайтом, скрывая реальный адрес перехода")
                )
            )
        )
    )
)

private fun encryptedBackupsAndSyncSectionEn() = PharosGuideSection(
    id = "backups_sync",
    title = "Encrypted backups",
    summary = "Passphrase-protected .phvault archives and optional cloud folder transfer",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "phvault_export_import",
            title = "Passphrase-encrypted backups",
            body = "Backups save your messages, spam rules, and chat preferences into a .phvault file protected with your passphrase. " +
                "Everything is encrypted on your device before the file is written, and your passphrase is cleared from memory once finished.",
            keywords = listOf("backup", "phvault", "export", "import", "encrypt", "passphrase", "restore")
        ),
        PharosGuideItem(
            id = "cloud_folder_bridge",
            title = "Transferring through a cloud folder",
            body = "You can store or pick .phvault files in a folder synced by Google Drive, Yandex Disk, or Proton Drive. " +
                "Your cloud app only sees the encrypted file, never your readable messages or filter rules.",
            keywords = listOf("cloud", "sync", "google drive", "yandex disk", "proton drive", "folder")
        )
    )
)

private fun encryptedBackupsAndSyncSectionRu() = PharosGuideSection(
    id = "backups_sync",
    title = "Резервные копии",
    summary = "Архивы .phvault под вашим паролем и перенос через облачную папку",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "phvault_export_import",
            title = "Копии с шифрованием по паролю",
            body = "Резервная копия сохраняет сообщения, правила спама и настройки чатов в файл .phvault, защищённый вашим паролем. " +
                "Данные шифруются на устройстве до записи в файл, а пароль очищается из памяти сразу после завершения.",
            keywords = listOf("резервная копия", "phvault", "экспорт", "импорт", "шифрование", "пароль", "восстановление")
        ),
        PharosGuideItem(
            id = "cloud_folder_bridge",
            title = "Перенос через облачную папку",
            body = "Файл .phvault можно хранить в папке, которую синхронизирует Google Drive, Яндекс Диск или Proton Drive. " +
                "Облачный клиент видит только зашифрованный файл, а не текст SMS или правила фильтрации.",
            keywords = listOf("облако", "синхронизация", "google drive", "яндекс диск", "proton drive", "папка")
        )
    )
)

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy",
    summary = "No tracking or ads, plus the difference between Standard and Offline editions",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "No tracking or advertising",
            body = "PharosMessages contains no tracking, no advertising IDs, and no background crash uploads. " +
                "The Standard edition includes an optional update check on GitHub Releases that sends no personal data and records every check in the local network log.",
            keywords = listOf("privacy", "tracking", "ads", "network log", "updates")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Offline edition",
            body = "The Offline edition has no internet permission at all. " +
                "Update checks and network access are completely unavailable — everything runs strictly on your device.",
            keywords = listOf("offline", "edition", "internet", "permission"),
            callout = PharosGuideCallout(
                title = "License",
                body = "Distributed under GPL-3.0-or-later with Section 7(b) attribution notices. Full details are in Settings → License & legal notices.",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun privacyAndEditionsSectionRu() = PharosGuideSection(
    id = "privacy_editions",
    title = "Приватность",
    summary = "Без слежки и рекламы, отличия версий «Стандарт» и «Офлайн»",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без отслеживания и рекламы",
            body = "В PharosMessages нет слежки, рекламных идентификаторов и скрытой отправки отчётов. " +
                "В версии «Стандарт» есть только необязательная проверка обновлений на GitHub без передачи личных данных; все проверки видны в локальном журнале сети.",
            keywords = listOf("приватность", "слежка", "реклама", "журнал сети", "обновления")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Офлайн-версия",
            body = "У сборки «Офлайн» полностью отсутствует доступ к интернету. " +
                "Проверка обновлений и любые сетевые обращения недоступны — приложение работает исключительно на устройстве.",
            keywords = listOf("офлайн", "версия", "интернет", "разрешения"),
            callout = PharosGuideCallout(
                title = "Лицензия",
                body = "Распространяется по лицензии GPL-3.0-or-later с уведомлениями по разделу 7(b). Подробности — в «Настройки → Лицензия и правовые уведомления».",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)

private fun technicalDetailsSectionEn() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Technical details",
    summary = "Process isolation, package verification, local filter engine, and lock-screen flags",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_process_isolation",
            title = "Process isolation & attachment handling",
            body = "MMS attachments are never parsed inside the main app process. By default, files are handed off to Arca (org.arca.viewer), " +
                "which parses untrusted payloads with Safe Rust inside a zero-import Wasm sandbox and an unprivileged isolated process. " +
                "When Arca-only mode is disabled in Settings, Messages falls back to an unexported GuestAttachmentSandboxService declared with " +
                "android:isolatedProcess=\"true\", running header/magic-byte checks, MIME and filename-spoofing checks, bounded text sanitization, " +
                "and EXIF-stripped PNG re-encoding for safe raster images.",
            keywords = listOf("isolatedProcess", "sandbox", "wasm", "rust", "exif", "mime", "GuestAttachmentSandboxService")
        ),
        PharosGuideItem(
            id = "tech_package_verification",
            title = "Package & signing certificate verification",
            body = "Before handing off any attachment URI to org.arca.viewer, PharosMessages verifies the installed package's signing certificate digest " +
                "against the official Pharos release signing key. Any package with a mismatched certificate is blocked to prevent spoofing, " +
                "and temporary FileProvider handoff files enforce a strict safe-extension allowlist.",
            keywords = listOf("org.arca.viewer", "signature", "certificate", "FileProvider", "verification", "PharosSuite")
        ),
        PharosGuideItem(
            id = "tech_local_rules",
            title = "Local rules & phone canonicalization",
            body = "Spam filtering runs entirely against local Room tables with zero network lookups. " +
                "Rules evaluate exact sender matches, leading prefix matches, and case-insensitive body keyword matches. " +
                "Russian numbers (+7, 8, and 10-digit formats) normalize to a single canonical +7 key across spam rules and merged conversations. " +
                "Explicit sender blocks take precedence over keyword allow rules, while sender allow rules override sender blocks.",
            keywords = listOf("Room", "canonical", "rules", "exact", "prefix", "keyword", "merge", "allThreadIds")
        ),
        PharosGuideItem(
            id = "tech_lock_screen_privacy",
            title = "Lock-screen redaction & screen privacy flags",
            body = "Incoming SMS and MMS notifications unconditionally apply NotificationCompat.VISIBILITY_PRIVATE together with a generic redacted " +
                "publicVersion so Android never renders sender names, message bodies, or codes on the lock screen. " +
                "Copied codes attach ClipDescription.EXTRA_IS_SENSITIVE on Android 13+. " +
                "Screen protection applies WindowManager.LayoutParams.FLAG_SECURE to block screenshots and recents previews. " +
                "Default SMS operations require Android ROLE_SMS, and the Offline flavor strips INTERNET and ACCESS_NETWORK_STATE in its manifest.",
            keywords = listOf("VISIBILITY_PRIVATE", "publicVersion", "EXTRA_IS_SENSITIVE", "FLAG_SECURE", "ROLE_SMS", "manifest")
        )
    )
)

private fun technicalDetailsSectionRu() = PharosGuideSection(
    id = HELP_TECHNICAL_DETAILS_SECTION_ID,
    title = "Технические подробности",
    summary = "Изоляция процессов, проверка пакетов, локальный движок правил и флаги уведомлений",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "tech_process_isolation",
            title = "Изоляция процессов и разбор вложений",
            body = "MMS-вложения никогда не разбираются в основном процессе приложения. По умолчанию файлы передаются в Arca (org.arca.viewer), " +
                "где недоверенные данные обрабатываются парсерами на Safe Rust внутри Wasm-песочницы без импортов и в изолированном процессе без разрешений. " +
                "При отключении режима «только через Arca» в настройках используется неэкспортируемый сервис GuestAttachmentSandboxService с флагом " +
                "android:isolatedProcess=\"true\": проверка сигнатур и MIME, защита от подмены имени файла, очистка текста и перекодирование безопасных растровых картинок в PNG без EXIF.",
            keywords = listOf("isolatedProcess", "песочница", "wasm", "rust", "exif", "mime", "GuestAttachmentSandboxService")
        ),
        PharosGuideItem(
            id = "tech_package_verification",
            title = "Проверка пакета и сертификата подписи",
            body = "Перед передачей URI вложения пакету org.arca.viewer приложение сверяет отпечаток сертификата подписи установленного пакета " +
                "с официальным релизным ключом Pharos. При несовпадении подписи передача блокируется для защиты от подмены, " +
                "а временные файлы FileProvider используют строгий белый список расширений.",
            keywords = listOf("org.arca.viewer", "подпись", "сертификат", "FileProvider", "проверка", "PharosSuite")
        ),
        PharosGuideItem(
            id = "tech_local_rules",
            title = "Локальные правила и нормализация номеров",
            body = "Фильтрация спама выполняется локально по таблицам Room без сетевых запросов. " +
                "Поддерживаются правила точного совпадения отправителя, совпадения по префиксу номера и поиска слова в тексте без учёта регистра. " +
                "Российские номера (+7, 8 и 10 цифр) приводятся к единому каноническому ключу +7 в правилах фильтрации и объединённых диалогах. " +
                "Явная блокировка отправителя важнее разрешения по слову, а разрешение отправителя перекрывает его блокировку.",
            keywords = listOf("Room", "канонизация", "правила", "exact", "prefix", "keyword", "объединение", "allThreadIds")
        ),
        PharosGuideItem(
            id = "tech_lock_screen_privacy",
            title = "Флаги скрытия на экране блокировки и защиты экрана",
            body = "Уведомления о входящих SMS и MMS всегда устанавливают NotificationCompat.VISIBILITY_PRIVATE и обезличенную публичную версию " +
                "(publicVersion), чтобы Android не показывал отправителя, текст и коды на экране блокировки. " +
                "Скопированные коды помечаются флагом ClipDescription.EXTRA_IS_SENSITIVE на Android 13+. " +
                "Защита от скриншотов применяет WindowManager.LayoutParams.FLAG_SECURE для блокировки снимков и миниатюр в списке задач. " +
                "Системные операции SMS требуют роль Android ROLE_SMS, а сборка «Офлайн» удаляет INTERNET и ACCESS_NETWORK_STATE в манифесте.",
            keywords = listOf("VISIBILITY_PRIVATE", "publicVersion", "EXTRA_IS_SENSITIVE", "FLAG_SECURE", "ROLE_SMS", "манифест")
        )
    )
)
