package team.pharos.dialer.ui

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
fun DialerHelpGuideScreen(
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
        subtitle = "PharosDialer",
        sections = sections,
        onBack = onBack,
        modifier = modifier
    )
}

internal fun buildEnglishGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    callRecordingSectionEn(),
    rulesAndDiagnosticsSectionEn(),
    encryptedVaultSectionEn(),
    spamBlocklistAndSpeedDialSectionEn(),
    backupAndPrivacySectionEn()
)

internal fun buildRussianGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    callRecordingSectionRu(),
    rulesAndDiagnosticsSectionRu(),
    encryptedVaultSectionRu(),
    spamBlocklistAndSpeedDialSectionRu(),
    backupAndPrivacySectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Default phone app, smart dialpad search, +7/8 call grouping, and dual-SIM",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "default_dialer_role",
            title = "Default phone app",
            body = "Setting PharosDialer as your default phone app lets it handle incoming and outgoing calls, " +
                "show the full in-call screen, apply spam screening rules, and run automatic call recording when enabled. " +
                "You can set it from the action pill on the Keypad screen or in Settings → Phone & SIM.",
            keywords = listOf("default", "dialer", "phone", "permission", "calls")
        ),
        PharosGuideItem(
            id = "smart_dialpad_search",
            title = "Smart dialpad search",
            body = "Type digits directly on the keypad to find contacts by Cyrillic or Latin names as well as phone numbers, " +
                "without switching keyboard layouts. Numbers starting with +7 and 8 match each other automatically. " +
                "Long-press 0 to enter + and long-press keys 1–9 to trigger assigned speed-dial contacts.",
            keywords = listOf("search", "smart", "dialpad", "keypad", "cyrillic", "latin", "contacts", "digits", "+7", "8")
        ),
        PharosGuideItem(
            id = "ru_number_grouping",
            title = "+7 and 8 call grouping",
            body = "Consecutive calls of the same direction on the same day are grouped into a single row in Recents, " +
                "even if one call arrived as +7, another as 8, and another as a 10-digit local number. " +
                "Tap the row to call back immediately, or tap the info button on the right to inspect call details, " +
                "pick a SIM card, block the caller, or open a saved recording.",
            keywords = listOf("+7", "8", "grouping", "recents", "call log", "history", "duplicate", "russian", "format")
        ),
        PharosGuideItem(
            id = "dual_sim",
            title = "Dual-SIM calling",
            body = "If your phone has two SIM cards, choose your default SIM in Settings → Phone & SIM or tap the SIM pill " +
                "on the keypad. In Recents, you can also pick a specific SIM when calling a number back.",
            keywords = listOf("sim", "dual", "dual-sim", "carrier", "default sim", "switch")
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Телефон по умолчанию, умный поиск, группировка +7/8 и две SIM",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "default_dialer_role",
            title = "Телефон по умолчанию",
            body = "Назначение PharosDialer телефоном по умолчанию позволяет принимать и совершать вызовы, " +
                "показывать экран разговора, фильтровать спам и запускать автозапись, если вы её включили. " +
                "Выбрать приложение можно кнопкой в шапке вкладки «Набор» или в «Настройки» → «Телефон и SIM».",
            keywords = listOf("по умолчанию", "телефон", "разрешение", "звонки")
        ),
        PharosGuideItem(
            id = "smart_dialpad_search",
            title = "Умный поиск на клавиатуре",
            body = "Набирайте цифры прямо на клавиатуре, чтобы мгновенно искать контакты по имени на кириллице и латинице " +
                "или по цифрам номера без переключения раскладки. Номера с +7 и 8 сопоставляются автоматически. " +
                "Удерживайте 0 для ввода «+», а клавиши 1–9 — для быстрого набора.",
            keywords = listOf("поиск", "умный", "клавиатура", "кириллица", "латиница", "контакты", "цифры", "+7", "8")
        ),
        PharosGuideItem(
            id = "ru_number_grouping",
            title = "Группировка вызовов +7 и 8",
            body = "Подряд идущие звонки одного направления за один день объединяются в одну строку журнала, " +
                "даже если один номер пришёл с +7, другой через 8, а третий без кода страны. " +
                "Нажмите на строку, чтобы сразу перезвонить, или на кнопку сведений справа, чтобы открыть детали, " +
                "выбрать SIM, заблокировать номер или прослушать запись.",
            keywords = listOf("+7", "8", "группировка", "журнал", "вызовы", "история", "дубли", "формат")
        ),
        PharosGuideItem(
            id = "dual_sim",
            title = "Работа с двумя SIM-картами",
            body = "Если в телефоне установлены две SIM-карты, выберите основную в «Настройки» → «Телефон и SIM» " +
                "или переключите её на экране набора. В журнале вызовов также можно выбрать нужную SIM для обратного звонка.",
            keywords = listOf("sim", "две sim", "dual-sim", "выбор sim", "оператор")
        )
    )
)

private fun callRecordingSectionEn() = PharosGuideSection(
    id = "call_recording",
    title = "Call recording",
    summary = "Standard vs Shizuku/Root modes, why you may not need them, and legal notice",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_modes_comparison",
            title = "Standard vs Shizuku and Root recording",
            body = "Modern Android restricts direct telephony line capture for regular apps, but call recording still works " +
                "without root or Shizuku. PharosDialer includes built-in Standard recording out of the box and explains " +
                "each optional privileged mode honestly below.",
            keywords = listOf(
                "recording", "record", "non-root", "standard", "shizuku", "root",
                "speakerphone", "microphone", "capture", "audio", "bridge", "legal", "consent"
            ),
            table = PharosGuideTable(
                headers = listOf("Mode", "What it does & needs", "Status in this build", "What to expect"),
                rows = listOf(
                    listOf(
                        "Standard (built-in, no Root or Shizuku)",
                        "Uses only the microphone permission — no root, no Shizuku, no helper apps. Automatically selects the best working microphone input on your phone, with optional auto-speakerphone assist.",
                        "Always included and ready once microphone access is granted.",
                        "Far-end voice clarity depends on device acoustics, microphone placement, and speakerphone volume. Wired or Bluetooth headsets may reduce or mute the other side. Run the 10-second audio check first."
                    ),
                    listOf(
                        "Shizuku (optional helper)",
                        "Shizuku is a third-party helper that lets compatible apps request privileged Android permissions without full root.",
                        "Shizuku bridge is not bundled in this build. Even if the Shizuku app is installed, PharosDialer cleanly uses Standard recording instead.",
                        "You do not need to install or configure Shizuku to record calls in PharosDialer."
                    ),
                    listOf(
                        "Root (optional, NOT required)",
                        "Uses direct privileged call-line capture only on rooted devices where system capture permission is granted and hardware/firmware allows it.",
                        "Optional and never required. If root or capture permission is absent or blocked by hardware, PharosDialer automatically falls back to Standard recording.",
                        "Not needed for normal use. Only relevant on already rooted devices where direct line capture is supported."
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Call recording legal notice",
                body = "Recording phone calls without the other party's consent or prior notice may be restricted or illegal " +
                    "in some countries and jurisdictions, and can carry civil or criminal penalties. " +
                    "Check the laws that apply to every participant before recording. Call recording is turned off by default, " +
                    "and you enable and use it strictly at your own risk and responsibility. " +
                    "An optional notice tone is available in Recording & diagnostics.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "why_no_shizuku_or_root",
            title = "Why you probably do not need Shizuku or Root",
            body = "Most people never need Shizuku or root. Standard recording works on ordinary unrooted phones using " +
                "only the microphone permission and optional auto-speakerphone. Rooting a phone weakens system security " +
                "boundaries and can break banking or work apps, while the Shizuku bridge is not bundled in this build. " +
                "Start with the 10-second audio check in Recording & diagnostics to see how well Standard recording captures on your device.",
            keywords = listOf("why", "need", "shizuku", "root", "standard", "unrooted", "safe", "optional")
        )
    )
)

private fun callRecordingSectionRu() = PharosGuideSection(
    id = "call_recording",
    title = "Запись звонков",
    summary = "Обычная запись, Shizuku и Root: зачем нужны, почему можно без них и закон",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_modes_comparison",
            title = "Стандартная запись, Shizuku и Root",
            body = "Современные версии Android ограничивают прямой захват телефонной линии для обычных приложений, " +
                "однако запись разговоров всё равно работает без root и Shizuku. В PharosDialer сразу встроена " +
                "стандартная запись, а ниже честно описаны отличия всех режимов.",
            keywords = listOf(
                "запись", "без root", "обычный", "стандартный", "shizuku", "root",
                "громкая связь", "линия", "звук", "микрофон", "мост", "закон", "согласие"
            ),
            table = PharosGuideTable(
                headers = listOf("Режим", "Что делает и что нужно", "Статус в этой сборке", "На что обратить внимание"),
                rows = listOf(
                    listOf(
                        "Стандартный (встроен, без Root и Shizuku)",
                        "Требуется только разрешение на микрофон — без root, Shizuku и сторонних программ. Приложение само подбирает рабочий источник микрофона и предлагает опциональную громкую связь.",
                        "Работает сразу после выдачи доступа к микрофону.",
                        "Слышимость собеседника зависит от акустики телефона, микрофона и громкой связи. В проводной или Bluetooth-гарнитуре голос собеседника может быть тихим или отсутствовать. Сначала запустите 10-секундную проверку звука."
                    ),
                    listOf(
                        "Shizuku (необязательно)",
                        "Сторонний помощник, позволяющий совместимым приложениям запрашивать расширенные права Android без полного root.",
                        "Мост Shizuku не встроен в эту сборку. Даже если приложение Shizuku установлено, PharosDialer спокойно использует стандартную запись.",
                        "Устанавливать или настраивать Shizuku для записи звонков в этой сборке не нужно."
                    ),
                    listOf(
                        "Root (необязательно, НЕ требуется)",
                        "Прямой привилегированный захват голосовой линии только на устройствах с root, выданным системным разрешением и поддержкой в прошивке.",
                        "Необязателен и никогда не требуется. Если root нет, доступ не выдан или ограничен железом, приложение автоматически работает в стандартном режиме.",
                        "Для обычной работы не нужен; актуален только на уже рутированных устройствах с аппаратной поддержкой."
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Правовое предупреждение о записи",
                body = "Запись телефонных разговоров без согласия или предварительного предупреждения собеседника может быть " +
                    "ограничена или запрещена законом в ряде стран и юрисдикций и влечь гражданскую или уголовную ответственность. " +
                    "Перед записью проверьте правила, действующие для всех участников разговора. Запись по умолчанию выключена; " +
                    "вы включаете и используете её строго на свой страх и риск и под свою ответственность. " +
                    "В разделе «Запись и диагностика» можно включить короткий звуковой сигнал начала записи.",
                tone = PharosCalloutTone.CAUTION
            )
        ),
        PharosGuideItem(
            id = "why_no_shizuku_or_root",
            title = "Почему Shizuku и Root обычно не нужны",
            body = "Большинству пользователей не требуются ни Shizuku, ни root. Стандартная запись работает на обычном телефоне " +
                "только с разрешением на микрофон и при желании с автогромкой связью. Получение root ослабляет защиту системы " +
                "и может нарушать работу банковских или рабочих приложений, а мост Shizuku не встроен в эту сборку. " +
                "Запустите 10-секундную проверку в «Запись и диагностика», чтобы заранее оценить качество стандартной записи на своём устройстве.",
            keywords = listOf("зачем", "нужен", "shizuku", "root", "стандартный", "без root", "безопасно", "необязательно")
        )
    )
)

private fun rulesAndDiagnosticsSectionEn() = PharosGuideSection(
    id = "rules_and_diagnostics",
    title = "Rules & diagnostics",
    summary = "Automatic recording filters, audio formats, and the 10-second live audio check",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_rules",
            title = "Automatic recording modes & rules",
            body = "Choose between Manual only, All calls, Unknown numbers only, Allowlist only (record only numbers you add), " +
                "and Except denylist (record every call except excluded numbers). Open Settings → Call recording → Recording rules " +
                "to manage your allowlist and denylist.",
            keywords = listOf("rules", "auto", "automatic", "allowlist", "denylist", "unknown", "manual")
        ),
        PharosGuideItem(
            id = "audio_diagnostics",
            title = "10-second audio check & formats",
            body = "Open Recording & diagnostics to run a live 10-second check across your device's microphone sources " +
                "(voice communication, voice recognition, and standard microphone). No audio is saved during the check. " +
                "You can choose M4A (broad compatibility), Opus (compact speech files on Android 10+), or WAV (uncompressed audio).",
            keywords = listOf("diagnostic", "probe", "test", "10-second", "m4a", "opus", "wav", "format", "speakerphone")
        )
    )
)

private fun rulesAndDiagnosticsSectionRu() = PharosGuideSection(
    id = "rules_and_diagnostics",
    title = "Правила и диагностика",
    summary = "Фильтры автозаписи, форматы и 10-секундная проверка микрофона",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_rules",
            title = "Режимы автозаписи и списки правил",
            body = "Доступны режимы: вручную, все вызовы, только неизвестные номера, только разрешённые (записывать только " +
                "добавленные номера) и кроме исключений (записывать все вызовы, кроме исключённых). " +
                "Управлять списками можно в «Настройки» → «Запись разговоров» → «Правила записи».",
            keywords = listOf("правила", "автозапись", "разрешённые", "исключения", "белый список", "чёрный список", "неизвестные")
        ),
        PharosGuideItem(
            id = "audio_diagnostics",
            title = "10-секундная проверка звука и форматы",
            body = "В разделе «Запись и диагностика» можно запустить 10-секундную проверку источников микрофона: " +
                "голосовая связь, распознавание речи и обычный микрофон. Во время теста аудио не сохраняется. " +
                "Доступны форматы M4A (широкая совместимость), Opus (компактные файлы для речи на Android 10+) и WAV (без сжатия).",
            keywords = listOf("диагностика", "проверка", "тест", "m4a", "opus", "wav", "формат", "громкая связь")
        )
    )
)

private fun encryptedVaultSectionEn() = PharosGuideSection(
    id = "encrypted_recordings_vault",
    title = "Encrypted recordings vault",
    summary = "Local encryption, retention auto-purge, notes, stars, and safe sharing",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "encrypted_local_storage",
            title = "Encrypted recordings vault",
            body = "Call recordings are saved inside an encrypted local vault protected by a device-bound key. " +
                "Files are decrypted only inside PharosDialer when you play or explicitly share a recording, " +
                "and temporary shared copies are wiped automatically afterward. Recordings are never uploaded automatically.",
            keywords = listOf("vault", "encrypted", "storage", "local", "security", "playback", "share", "private")
        ),
        PharosGuideItem(
            id = "auto_purge_retention",
            title = "Retention & permanent deletion",
            body = "In Recording & diagnostics → Retention, pick Keep forever, 30 days, 90 days, or 180 days to clean up " +
                "older recordings automatically. Deleting a recording manually overwrites and permanently removes " +
                "the encrypted file from this device.",
            keywords = listOf("retention", "purge", "auto-purge", "delete", "wipe", "30 days", "90 days", "180 days", "forever")
        ),
        PharosGuideItem(
            id = "notes_and_stars",
            title = "Player, notes, stars, and sorting",
            body = "Inside the recording player, scrub along the waveform, change playback speed, add private notes, " +
                "or star important conversations. Use search, filter chips, and sorting (Newest, Longest, Largest) " +
                "on the Recordings tab to find them quickly.",
            keywords = listOf("player", "waveform", "speed", "notes", "star", "starred", "filter", "sort", "search")
        )
    )
)

private fun encryptedVaultSectionRu() = PharosGuideSection(
    id = "encrypted_recordings_vault",
    title = "Хранилище записей",
    summary = "Локальное шифрование, автоочистка, заметки, избранное и безопасная отправка",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "encrypted_local_storage",
            title = "Зашифрованное хранилище записей",
            body = "Записи разговоров сохраняются в зашифрованном хранилище на устройстве под защитой локального ключа. " +
                "Файлы расшифровываются только внутри PharosDialer при воспроизведении или когда вы сами делитесь записью, " +
                "а временные копии затем автоматически стираются. Автоматической выгрузки в облако нет.",
            keywords = listOf("хранилище", "шифрование", "локально", "безопасность", "плеер", "поделиться", "приватность")
        ),
        PharosGuideItem(
            id = "auto_purge_retention",
            title = "Сроки хранения и безвозвратное удаление",
            body = "В «Запись и диагностика» → «Хранение записей» выберите бессрочное хранение, 30, 90 или 180 дней " +
                "для автоматической очистки старых записей. Ручное удаление перезаписывает и безвозвратно стирает " +
                "зашифрованный файл с устройства.",
            keywords = listOf("хранение", "автоочистка", "удаление", "30 дней", "90 дней", "180 дней", "бессрочно")
        ),
        PharosGuideItem(
            id = "notes_and_stars",
            title = "Плеер, заметки, избранное и сортировка",
            body = "В плеере можно перематывать запись по звуковой волне, менять скорость воспроизведения, добавлять личные " +
                "заметки и отмечать важные разговоры звездой. На вкладке «Записи» работают поиск, фильтры и сортировка " +
                "(сначала новые, по длительности, по размеру).",
            keywords = listOf("плеер", "волна", "скорость", "заметки", "избранное", "фильтр", "сортировка", "поиск")
        )
    )
)

private fun spamBlocklistAndSpeedDialSectionEn() = PharosGuideSection(
    id = "blocklist_speed_dial",
    title = "Spam, blocklist & speed dial",
    summary = "Block spam calls with flexible rules and assign quick-dial keys 1–9",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "blocklist_screening",
            title = "Spam filter & blocklist",
            body = "Create exact number, prefix, or wildcard mask rules (* for any digits, ? for one digit) to block spam " +
                "and unwanted callers. Russian +7 and 8 formats match automatically, and emergency numbers are always protected " +
                "from blocking. You can also reject hidden numbers, add trusted allowlist exceptions, check any number in the " +
                "rule tester, and import or export rules as a JSON file.",
            keywords = listOf("blocklist", "spam", "screening", "mask", "prefix", "hidden", "allowlist", "emergency", "import", "export")
        ),
        PharosGuideItem(
            id = "speed_dial",
            title = "Speed dial (keys 1–9)",
            body = "Assign up to 9 contacts to keypad keys 1–9 in Settings → Phone & SIM → Speed dial or directly from the keypad. " +
                "Long-press a key to dial the assigned number immediately.",
            keywords = listOf("speed dial", "quick dial", "keys", "long press", "1-9", "shortcut")
        )
    )
)

private fun spamBlocklistAndSpeedDialSectionRu() = PharosGuideSection(
    id = "blocklist_speed_dial",
    title = "Спам, чёрный список и набор",
    summary = "Блокировка спама по номеру, префиксу или маске и клавиши 1–9",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "blocklist_screening",
            title = "Защита от спама и чёрный список",
            body = "Добавляйте правила по точному номеру, префиксу или маске (* — любые цифры, ? — одна цифра), чтобы " +
                "блокировать спам и нежелательные вызовы. Варианты с +7 и 8 распознаются одинаково, а экстренные номера " +
                "всегда защищены от блокировки. Можно также отклонять скрытые номера, задавать разрешённые исключения, " +
                "проверять номера во встроенном тестере и импортировать или экспортировать правила в файл JSON.",
            keywords = listOf("чёрный список", "спам", "фильтр", "маска", "префикс", "скрытые", "исключения", "экстренные", "импорт", "экспорт")
        ),
        PharosGuideItem(
            id = "speed_dial",
            title = "Быстрый набор (клавиши 1–9)",
            body = "Назначьте до 9 контактов на клавиши 1–9 в «Настройки» → «Телефон и SIM» → «Быстрый набор» или прямо с экрана набора. " +
                "Удерживайте клавишу на клавиатуре, чтобы сразу позвонить.",
            keywords = listOf("быстрый набор", "клавиши", "удержание", "1-9")
        )
    )
)

private fun backupAndPrivacySectionEn() = PharosGuideSection(
    id = "backup_and_privacy",
    title = "Backup & privacy",
    summary = "Offline vs standard edition, encrypted folder backups, and zero telemetry",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "offline_vs_standard",
            title = "Offline edition vs Standard edition",
            body = "The offline edition removes network access completely and disables update checks and remote sync. " +
                "Local encrypted folder backups and blocklist rule import/export work in both editions.",
            keywords = listOf("offline", "standard", "edition", "network", "internet", "updates")
        ),
        PharosGuideItem(
            id = "encrypted_backups",
            title = "Encrypted local folder backups",
            body = "Back up your speed dial slots, blocklist, and recording rules to a folder you choose on your device, " +
                "protected by your passphrase. PharosDialer does not store your passphrase and cannot recover it if forgotten.",
            keywords = listOf("backup", "sync", "folder", "passphrase", "encrypted", "restore"),
            callout = PharosGuideCallout(
                title = "Keep your passphrase safe",
                body = "Encrypted backup files cannot be opened without your passphrase.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Zero telemetry & network log",
            body = "PharosDialer has no analytics, no ad SDKs, no crash trackers, and no background data collection. " +
                "In Settings → Privacy & data → Network log, you can review every outbound request (such as optional release checks in the standard edition). " +
                "Log entries never include passwords, tokens, or call contents.",
            keywords = listOf("privacy", "telemetry", "analytics", "ads", "tracking", "network", "log", "audit")
        )
    )
)

private fun backupAndPrivacySectionRu() = PharosGuideSection(
    id = "backup_and_privacy",
    title = "Копии и приватность",
    summary = "Офлайн- и стандартная версии, локальные копии и отсутствие телеметрии",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "offline_vs_standard",
            title = "Офлайн-версия и стандартная версия",
            body = "Офлайн-версия полностью лишена доступа к сети, отключает проверку обновлений и удалённую синхронизацию. " +
                "Локальные зашифрованные копии в выбранной папке и импорт/экспорт правил фильтрации работают в обеих версиях.",
            keywords = listOf("офлайн", "стандартная", "версия", "сеть", "интернет", "обновления")
        ),
        PharosGuideItem(
            id = "encrypted_backups",
            title = "Зашифрованные копии в локальной папке",
            body = "Сохраняйте быстрый набор, чёрный список и правила записи в выбранную папку на устройстве под защитой " +
                "вашей парольной фразы. Приложение не хранит парольную фразу и не сможет её восстановить при утере.",
            keywords = listOf("копия", "синхронизация", "папка", "парольная фраза", "шифрование", "восстановление"),
            callout = PharosGuideCallout(
                title = "Сохраните парольную фразу",
                body = "Зашифрованные резервные копии невозможно открыть без вашей парольной фразы.",
                tone = PharosCalloutTone.INFO
            )
        ),
        PharosGuideItem(
            id = "zero_telemetry",
            title = "Без телеметрии и с журналом сети",
            body = "В PharosDialer нет аналитики, рекламных модулей, трекеров и скрытого сбора данных. " +
                "В «Настройки» → «Приватность и данные» → «Журнал сети» можно проверить исходящие запросы " +
                "(например, проверку релизов в стандартной версии). Пароли, ключи и содержимое вызовов в журнал не попадают.",
            keywords = listOf("приватность", "телеметрия", "аналитика", "реклама", "трекеры", "журнал", "сеть")
        )
    )
)
