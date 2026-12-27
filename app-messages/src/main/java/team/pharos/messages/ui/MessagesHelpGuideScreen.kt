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

private fun buildEnglishMessagesGuideSections(): List<PharosGuideSection> = listOf(
    defaultSmsRoleSectionEn(),
    mmsAttachmentsAndArcaSectionEn(),
    dualSimAndSegmentsSectionEn(),
    otpAndLockScreenSectionEn(),
    spamRulesAndQuarantineSectionEn(),
    safeLinkInspectionSectionEn(),
    encryptedBackupsAndSyncSectionEn(),
    privacyAndEditionsSectionEn()
)

private fun buildRussianMessagesGuideSections(): List<PharosGuideSection> = listOf(
    defaultSmsRoleSectionRu(),
    mmsAttachmentsAndArcaSectionRu(),
    dualSimAndSegmentsSectionRu(),
    otpAndLockScreenSectionRu(),
    spamRulesAndQuarantineSectionRu(),
    safeLinkInspectionSectionRu(),
    encryptedBackupsAndSyncSectionRu(),
    privacyAndEditionsSectionRu()
)

private fun defaultSmsRoleSectionEn() = PharosGuideSection(
    id = "default_sms_role",
    title = "SMS role",
    summary = "What works right away and what requires the Android default SMS role",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "before_vs_after_role",
            title = "Before vs after setting Pharos Messages as default",
            body = "Android restricts SMS writing, receiving, and deletion strictly to the active default SMS app. " +
                "You can browse existing conversations, search locally, inspect links, extract verification codes, " +
                "and export encrypted backups in read-only mode before switching.",
            keywords = listOf(
                "default", "sms", "role", "read-only", "permissions", "send", "receive", "delete", "ROLE_SMS"
            ),
            table = PharosGuideTable(
                caption = "Capabilities by role status",
                headers = listOf("Feature", "Mode required"),
                rows = listOf(
                    listOf("Browse threads & search", "Read-only & default"),
                    listOf("Extract OTP codes & inspect links", "Read-only & default"),
                    listOf("Export .phvault backups", "Read-only & default"),
                    listOf("Send & receive SMS/MMS", "Default SMS only"),
                    listOf("Mark read & delete threads", "Default SMS only"),
                    listOf("Quarantine incoming spam", "Default SMS only")
                )
            )
        )
    )
)

private fun defaultSmsRoleSectionRu() = PharosGuideSection(
    id = "default_sms_role",
    title = "Роль SMS",
    summary = "Что работает сразу, а что требует системную роль SMS по умолчанию",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "before_vs_after_role",
            title = "До и после назначения основным приложением",
            body = "Android разрешает запись, приём и удаление SMS только приложению по умолчанию. " +
                "До переключения можно просматривать существующие чаты, искать по истории, проверять ссылки, " +
                "копировать коды подтверждения и выгружать зашифрованные резервные копии.",
            keywords = listOf(
                "по умолчанию", "sms", "роль", "чтение", "просмотр", "разрешения", "отправка", "приём", "удаление", "ROLE_SMS"
            ),
            table = PharosGuideTable(
                caption = "Возможности в зависимости от роли",
                headers = listOf("Функция", "Нужный режим"),
                rows = listOf(
                    listOf("Просмотр чатов и поиск", "Чтение и основное"),
                    listOf("Коды OTP и проверка ссылок", "Чтение и основное"),
                    listOf("Экспорт копий .phvault", "Чтение и основное"),
                    listOf("Отправка и приём SMS/MMS", "Только основное"),
                    listOf("Отметка прочитанных и удаление", "Только основное"),
                    listOf("Карантин входящего спама", "Только основное")
                )
            )
        )
    )
)

private fun mmsAttachmentsAndArcaSectionEn() = PharosGuideSection(
    id = "mms_attachments_arca",
    title = "MMS & Arca",
    summary = "Dedicated SMS/MMS inbox, Arca Wasm sandbox, and optional guest inspection",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dedicated_inbox_exclusivity",
            title = "Dedicated SMS/MMS inbox",
            body = "Setting Pharos Messages as your default SMS app ensures incoming SMS and MMS messages are delivered only here, " +
                "keeping conversations, codes, and quarantined spam inside one local inbox. Attachments are never rendered automatically inside chat bubbles.",
            keywords = listOf("mms", "dedicated", "inbox", "exclusive", "default", "sms", "attachments")
        ),
        PharosGuideItem(
            id = "arca_wasm_handoff",
            title = "Opening attachments through Arca",
            body = "By default, every MMS attachment opens only through Arca (org.arca.viewer). Arca parses untrusted files using Safe Rust inside a zero-import Wasm sandbox and isolatedProcess with zero permissions. " +
                "Messages verifies Arca's official signing certificate before handing off a file and blocks handoff if an unofficial build is detected. " +
                "Install or update Arca through PharosSuite.",
            keywords = listOf("arca", "wasm", "rust", "sandbox", "isolatedProcess", "signature", "PharosSuite", "install"),
            callout = PharosGuideCallout(
                title = "Realistic security boundary",
                body = "Isolating file parsing sharply reduces risk inside Messages, but no app sandbox can guarantee immunity to Android OS or kernel bugs.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "guest_isolated_mode",
            title = "Optional basic guest inspection",
            body = "If you turn off \"Open attachments only in Arca\" in Settings, Messages routes attachments through a throwaway isolatedProcess guest inspector instead of Arca's Wasm sandbox. " +
                "Guest mode checks magic bytes, filename spoofing, and MIME mismatches, displays bounded sanitized plain text, and re-encodes safe raster images (PNG/JPEG/GIF/WebP) as EXIF-stripped PNGs. " +
                "Executables, macros, active scripts, PDFs, Office files, and archives are not rendered inside Messages — use Arca to open them.",
            keywords = listOf("guest", "isolated_app", "isolatedProcess", "exif", "png", "pdf", "office", "zip", "blocked")
        )
    )
)

private fun mmsAttachmentsAndArcaSectionRu() = PharosGuideSection(
    id = "mms_attachments_arca",
    title = "MMS и Arca",
    summary = "Отдельные входящие SMS/MMS, песочница Arca Wasm и гостевая проверка",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dedicated_inbox_exclusivity",
            title = "Отдельные входящие SMS и MMS",
            body = "Когда Pharos Messages назначен приложением SMS по умолчанию, входящие SMS и MMS поступают только сюда — " +
                "переписки, коды и карантин остаются в одном локальном приложении. Вложения никогда не отображаются автоматически внутри сообщений.",
            keywords = listOf("mms", "входящие", "отдельное", "по умолчанию", "sms", "вложения")
        ),
        PharosGuideItem(
            id = "arca_wasm_handoff",
            title = "Открытие вложений через Arca",
            body = "По умолчанию все MMS-вложения открываются только через Arca (org.arca.viewer). Arca разбирает недоверенные файлы парсерами на Safe Rust в Wasm-песочнице без импортов и isolatedProcess без разрешений. " +
                "Перед передачей файла Сообщения проверяют официальную подпись Arca и блокируют запуск при обнаружении неофициальной сборки. " +
                "Устанавливайте и обновляйте Arca через PharosSuite.",
            keywords = listOf("arca", "wasm", "rust", "песочница", "isolatedProcess", "подпись", "PharosSuite", "установка"),
            callout = PharosGuideCallout(
                title = "Границы защиты",
                body = "Изоляция разбора файлов заметно снижает риск внутри Сообщений, но ни одна песочница не гарантирует защиту от уязвимостей ОС или ядра Android.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "guest_isolated_mode",
            title = "Необязательная гостевая проверка",
            body = "Если отключить «Открывать вложения только через Arca» в настройках, вложения проходят базовую проверку в отдельном isolatedProcess вместо полной Wasm-песочницы Arca. " +
                "Гостевой режим проверяет сигнатуры файла, подмену имени и несоответствие MIME, показывает ограниченный очищенный текст и перекодирует безопасные растровые картинки (PNG/JPEG/GIF/WebP) в PNG без EXIF. " +
                "Исполняемые файлы, макросы, активные скрипты, PDF, документы Office и архивы внутри Сообщений не отображаются — для них нужен Arca.",
            keywords = listOf("гостевой", "isolated_app", "isolatedProcess", "exif", "png", "pdf", "office", "zip", "блокировка")
        )
    )
)

private fun dualSimAndSegmentsSectionEn() = PharosGuideSection(
    id = "dual_sim_segments",
    title = "SIM & segments",
    summary = "Choosing a SIM slot and how GSM-7 vs UCS-2 changes SMS length limits",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dual_sim_choice",
            title = "Picking a SIM card",
            body = "On dual-SIM devices, you can select the outgoing SIM directly in the composer before sending. " +
                "The selected SIM is remembered while composing and shown per message in the conversation.",
            keywords = listOf("sim", "dual sim", "slot", "carrier", "send", "subscription")
        ),
        PharosGuideItem(
            id = "segment_limits",
            title = "GSM-7 vs UCS-2 segment calculation",
            body = "SMS carriers split long messages into segments based on character encoding. " +
                "Standard Latin text uses GSM-7; a single Cyrillic letter or special symbol switches the entire message to UCS-2. " +
                "Extended GSM-7 symbols (^ { } \\ [ ~ ] | €) count as two septets each.",
            keywords = listOf("gsm", "gsm-7", "ucs-2", "segments", "160", "153", "70", "67", "length", "encoding", "cyrillic"),
            table = PharosGuideTable(
                caption = "Character limits per SMS encoding",
                headers = listOf("Encoding", "Single / segment"),
                rows = listOf(
                    listOf("GSM-7 (Latin & basic symbols)", "160 / 153 septets"),
                    listOf("UCS-2 (Cyrillic & Unicode)", "70 / 67 code units")
                )
            )
        )
    )
)

private fun dualSimAndSegmentsSectionRu() = PharosGuideSection(
    id = "dual_sim_segments",
    title = "SIM и сегменты",
    summary = "Выбор SIM-карты и расчёт длины сообщений в GSM-7 и UCS-2",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "dual_sim_choice",
            title = "Выбор SIM для отправки",
            body = "На устройствах с двумя SIM-картами можно выбрать нужную SIM прямо в поле ввода перед отправкой сообщения. " +
                "Активная SIM отображается в чате и при создании нового сообщения.",
            keywords = listOf("sim", "две сим", "слот", "оператор", "отправка")
        ),
        PharosGuideItem(
            id = "segment_limits",
            title = "Расчёт сегментов GSM-7 и UCS-2",
            body = "Длинные SMS делятся на сегменты в зависимости от кодировки. " +
                "Латиница передаётся в GSM-7, но даже один символ кириллицы или Юникода переключает всё сообщение в UCS-2. " +
                "Расширенные символы GSM-7 (^ { } \\ [ ~ ] | €) занимают два септета.",
            keywords = listOf("gsm", "gsm-7", "ucs-2", "сегменты", "160", "153", "70", "67", "длина", "кодировка", "кириллица"),
            table = PharosGuideTable(
                caption = "Лимиты символов по кодировке SMS",
                headers = listOf("Кодировка", "1 SMS / сегмент"),
                rows = listOf(
                    listOf("GSM-7 (латиница)", "160 / 153 септета"),
                    listOf("UCS-2 (кириллица и Юникод)", "70 / 67 UTF-16")
                )
            )
        )
    )
)

private fun otpAndLockScreenSectionEn() = PharosGuideSection(
    id = "otp_lock_screen",
    title = "OTP & lock",
    summary = "Local code extraction, redacted notifications, and sensitive clipboard handling",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "otp_extraction",
            title = "Quick one-tap OTP copy",
            body = "Verification codes are detected strictly on your device using local pattern matching for both English and Russian messages. " +
                "On Android 13 and newer, copied codes are flagged as sensitive so the system clipboard hides previews and clears them automatically.",
            keywords = listOf("otp", "code", "verification", "clipboard", "sensitive", "2fa", "pin")
        ),
        PharosGuideItem(
            id = "lock_screen_redaction",
            title = "Always-on lock-screen redaction",
            body = "Incoming message notifications use Android VISIBILITY_PRIVATE with a redacted public preview. " +
                "Sender names, message text, and one-time codes are never shown on the lock screen.",
            keywords = listOf("lock screen", "notification", "redacted", "VISIBILITY_PRIVATE", "preview", "privacy"),
            callout = PharosGuideCallout(
                title = "Always active",
                body = "Lock-screen redaction cannot be accidentally turned off, keeping codes and senders hidden when the device is locked.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun otpAndLockScreenSectionRu() = PharosGuideSection(
    id = "otp_lock_screen",
    title = "Коды OTP",
    summary = "Локальное распознавание кодов, скрытые уведомления и защита буфера обмена",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "otp_extraction",
            title = "Быстрое копирование кода",
            body = "Коды подтверждения распознаются локально на устройстве без отправки текста наружу (поддерживаются русские и английские шаблоны). " +
                "На Android 13 и выше скопированный код помечается как конфиденциальный — система скрывает его в превью буфера обмена.",
            keywords = listOf("otp", "код", "подтверждение", "буфер обмена", "2fa", "пин")
        ),
        PharosGuideItem(
            id = "lock_screen_redaction",
            title = "Скрытие содержимого на экране блокировки",
            body = "Уведомления о новых сообщениях всегда используют VISIBILITY_PRIVATE и обезличенную публичную версию. " +
                "Имена отправителей, текст сообщений и одноразовые коды не отображаются на заблокированном экране.",
            keywords = listOf("экран блокировки", "уведомления", "VISIBILITY_PRIVATE", "превью", "приватность"),
            callout = PharosGuideCallout(
                title = "Включено постоянно",
                body = "Защиту превью на экране блокировки нельзя случайно отключить — коды и отправители всегда скрыты до разблокировки.",
                tone = PharosCalloutTone.INFO
            )
        )
    )
)

private fun spamRulesAndQuarantineSectionEn() = PharosGuideSection(
    id = "spam_quarantine",
    title = "Spam filters",
    summary = "On-device EXACT, PREFIX, and KEYWORD rules with allow-over-block priority",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "rule_types_priority",
            title = "Rule types & priority",
            body = "Filter rules run entirely offline against incoming messages. You can match an exact sender (EXACT), " +
                "a leading number prefix (PREFIX), or a phrase inside the message body (KEYWORD). " +
                "Russian numbers in +7, 8, and 10-digit formats are normalized automatically. " +
                "ALLOW rules always take priority over BLOCK rules, regardless of creation order.",
            keywords = listOf("spam", "filter", "block", "allow", "exact", "prefix", "keyword", "priority", "rules")
        ),
        PharosGuideItem(
            id = "quarantine_restore",
            title = "Restoring from quarantine",
            body = "Blocked incoming messages are stored in local quarantine on the Blocked tab instead of being permanently lost. " +
                "Open any quarantined message to restore it back to your conversations or delete it permanently.",
            keywords = listOf("quarantine", "restore", "blocked", "recover", "delete")
        )
    )
)

private fun spamRulesAndQuarantineSectionRu() = PharosGuideSection(
    id = "spam_quarantine",
    title = "Спам-фильтры",
    summary = "Правила EXACT, PREFIX и KEYWORD с приоритетом разрешений над блокировкой",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "rule_types_priority",
            title = "Типы правил и приоритет",
            body = "Фильтрация выполняется полностью на устройстве. Доступны совпадение по точному отправителю (EXACT), " +
                "по префиксу номера (PREFIX) и по ключевому слову в тексте (KEYWORD). " +
                "Российские номера в форматах +7, 8 и 10 цифр нормализуются автоматически. " +
                "Правила ALLOW всегда имеют приоритет над BLOCK независимо от порядка создания.",
            keywords = listOf("спам", "фильтр", "блок", "allow", "exact", "prefix", "keyword", "приоритет", "правила")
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
    summary = "Strictly offline URL checks with zero prefetching and zero WebView",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "link_warning_flags",
            title = "What Pharos Messages checks locally",
            body = "URLs in message bodies are analyzed strictly offline with zero network calls, zero DNS lookups, " +
                "zero link prefetching, and zero embedded WebView rendering. Warnings highlight common phishing patterns:",
            keywords = listOf("link", "url", "phishing", "punycode", "ip", "shortener", "http", "mixed script", "userinfo", "webview", "prefetch"),
            table = PharosGuideTable(
                caption = "Offline link warning flags",
                headers = listOf("Flag", "Meaning"),
                rows = listOf(
                    listOf("Punycode (xn--)", "Internationalized domain that may imitate a trusted name"),
                    listOf("IP host", "Raw IPv4 or IPv6 address instead of a normal domain"),
                    listOf("Shortener", "Redirect domain (such as bit.ly, clck.ru, vk.cc) hiding the target"),
                    listOf("Insecure HTTP", "Unencrypted http:// connection without TLS"),
                    listOf("Mixed script", "Domain mixes alphabets (for example Latin and Cyrillic)"),
                    listOf("Userinfo (@)", "Address contains user@host syntax that can obscure the real host")
                )
            )
        )
    )
)

private fun safeLinkInspectionSectionRu() = PharosGuideSection(
    id = "safe_links",
    title = "Ссылки",
    summary = "Анализ URL строго офлайн без предзагрузки и без WebView",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "link_warning_flags",
            title = "Какие признаки проверяются локально",
            body = "Ссылки в тексте сообщений разбираются только на устройстве: без сетевых запросов, без DNS-обращений, " +
                "без предзагрузки превью и без встроенного WebView. Приложение предупреждает о типичных признаках фишинга:",
            keywords = listOf("ссылка", "url", "фишинг", "punycode", "ip", "сокращатель", "http", "смешанный алфавит", "userinfo", "webview"),
            table = PharosGuideTable(
                caption = "Предупреждения при проверке ссылок",
                headers = listOf("Признак", "Что означает"),
                rows = listOf(
                    listOf("Punycode (xn--)", "Интернационализированный домен, способный имитировать знакомый сайт"),
                    listOf("IP-адрес", "Прямой адрес IPv4 или IPv6 вместо обычного доменного имени"),
                    listOf("Сокращатель", "Сервис перенаправления (bit.ly, clck.ru, vk.cc и др.), скрывающий адрес"),
                    listOf("HTTP без шифрования", "Незащищённое соединение http:// без TLS"),
                    listOf("Смешанный алфавит", "Смешение букв разных систем письма (например латиницы и кириллицы)"),
                    listOf("Userinfo (@)", "Синтаксис user@host, способный скрыть настоящий домен")
                )
            )
        )
    )
)

private fun encryptedBackupsAndSyncSectionEn() = PharosGuideSection(
    id = "backups_sync",
    title = "Vault backups",
    summary = "Passphrase-protected archives and folder bridge compatibility",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "phvault_export_import",
            title = "Safe write-after-encrypt backups",
            body = "Backups export messages, spam rules, and conversation preferences into a passphrase-encrypted .phvault archive. " +
                "Data is encrypted before writing to storage, and passphrase buffers are wiped from memory once the operation finishes.",
            keywords = listOf("backup", "phvault", "export", "import", "encrypt", "passphrase", "restore")
        ),
        PharosGuideItem(
            id = "cloud_folder_bridge",
            title = "Syncing through a folder bridge",
            body = "You can save or pick .phvault files inside a folder synced by Google Drive, Yandex Disk, or Proton Drive. " +
                "Your cloud app only ever sees encrypted archive bytes, never plaintext SMS content or filter rules.",
            keywords = listOf("cloud", "sync", "google drive", "yandex disk", "proton drive", "folder bridge", "saf")
        )
    )
)

private fun encryptedBackupsAndSyncSectionRu() = PharosGuideSection(
    id = "backups_sync",
    title = "Копии .phvault",
    summary = "Архивы с паролем и перенос через папки облачных сервисов",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "phvault_export_import",
            title = "Шифрование перед записью",
            body = "Резервная копия сохраняет сообщения, правила спама и настройки чатов в архив .phvault, зашифрованный вашим паролем. " +
                "Данные шифруются до записи в файл, а буфер пароля очищается из памяти сразу после завершения операции.",
            keywords = listOf("резервная копия", "phvault", "экспорт", "импорт", "шифрование", "пароль", "восстановление")
        ),
        PharosGuideItem(
            id = "cloud_folder_bridge",
            title = "Обмен через облачную папку",
            body = "Файл .phvault можно хранить в папке, которую синхронизирует Google Drive, Яндекс Диск или Proton Drive. " +
                "Облачный клиент видит только зашифрованный архив, а не текст SMS или правила фильтрации.",
            keywords = listOf("облако", "синхронизация", "google drive", "яндекс диск", "proton drive", "saf")
        )
    )
)

private fun privacyAndEditionsSectionEn() = PharosGuideSection(
    id = "privacy_editions",
    title = "Privacy",
    summary = "Zero telemetry, zero analytics, and the difference between Standard and Offline builds",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "No tracking or analytics",
            body = "Pharos Messages contains zero telemetry, zero analytics SDKs, zero crash reporters, and zero advertising identifiers. " +
                "The Standard edition includes an optional GitHub Releases update checker that sends no personal data and logs outbound checks in the local network log.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "network log", "updates")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Offline edition",
            body = "The Offline edition removes all internet permissions at the Android manifest level. " +
                "Update checks and remote network calls are completely unavailable — everything runs strictly on your device.",
            keywords = listOf("offline", "edition", "flavor", "manifest", "internet", "permission"),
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
    summary = "Без телеметрии и аналитики, отличия версий Стандарт и Офлайн",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без отслеживания и аналитики",
            body = "В Pharos Messages нет телеметрии, систем аналитики, автоматической отправки отчётов о сбоях и рекламных идентификаторов. " +
                "В версии «Стандарт» есть только необязательная проверка релизов GitHub без передачи личных данных; все обращения фиксируются в локальном журнале сети.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "журнал сети", "обновления")
        ),
        PharosGuideItem(
            id = "offline_edition",
            title = "Офлайн-версия",
            body = "В сборке «Офлайн» сетевые разрешения полностью удалены из манифеста Android. " +
                "Проверка обновлений и любые исходящие запросы недоступны — приложение работает исключительно локально.",
            keywords = listOf("офлайн", "версия", "сборка", "манифест", "интернет", "разрешения"),
            callout = PharosGuideCallout(
                title = "Лицензия",
                body = "Распространяется по лицензии GPL-3.0-or-later с уведомлениями по разделу 7(b). Подробности — в «Настройки → Лицензия и правовые уведомления».",
                tone = PharosCalloutTone.NEUTRAL
            )
        )
    )
)
