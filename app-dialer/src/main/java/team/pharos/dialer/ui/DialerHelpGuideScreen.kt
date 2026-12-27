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

private fun buildEnglishGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionEn(),
    callRecordingSectionEn(),
    rulesAndDiagnosticsSectionEn(),
    storageAndRetentionSectionEn(),
    blocklistAndSpeedDialSectionEn(),
    backupAndPrivacySectionEn()
)

private fun buildRussianGuideSections(): List<PharosGuideSection> = listOf(
    gettingStartedSectionRu(),
    callRecordingSectionRu(),
    rulesAndDiagnosticsSectionRu(),
    storageAndRetentionSectionRu(),
    blocklistAndSpeedDialSectionRu(),
    backupAndPrivacySectionRu()
)

private fun gettingStartedSectionEn() = PharosGuideSection(
    id = "getting_started",
    title = "Getting started",
    summary = "Default phone role, Cyrillic/Latin T9 search, and dual-SIM calling",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "default_dialer_role",
            title = "Default phone app (ROLE_DIALER)",
            body = "Setting PharosDialer as your default phone app lets it handle incoming and outgoing calls, " +
                "display the full in-call screen, apply call screening rules, and run automatic call recording when enabled. " +
                "You can grant the role from the button on the Keypad header or in Settings → Phone & SIM.",
            keywords = listOf("default", "dialer", "role", "ROLE_DIALER", "phone", "permission", "calls")
        ),
        PharosGuideItem(
            id = "t9_search",
            title = "Cyrillic & Latin T9 search",
            body = "Type digits directly on the keypad to search both Cyrillic and Latin contact names as well as phone numbers. " +
                "For example, pressing digits matches letters from either alphabet without switching languages.",
            keywords = listOf("t9", "search", "keypad", "cyrillic", "latin", "contacts", "digits")
        ),
        PharosGuideItem(
            id = "dual_sim",
            title = "Dual-SIM selection",
            body = "If your device has two SIM cards, choose your default SIM in Settings → Phone & SIM or tap the SIM indicator " +
                "on the keypad. From Recents, you can also pick a specific SIM when calling a number back.",
            keywords = listOf("sim", "dual", "dual-sim", "carrier", "default sim", "switch")
        )
    )
)

private fun gettingStartedSectionRu() = PharosGuideSection(
    id = "getting_started",
    title = "Начало работы",
    summary = "Роль телефона, поиск T9 на кириллице и латинице, выбор SIM",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "default_dialer_role",
            title = "Телефон по умолчанию (ROLE_DIALER)",
            body = "Назначение PharosDialer приложением телефона по умолчанию позволяет принимать и совершать вызовы, " +
                "показывать экран разговора, фильтровать входящие звонки и включать автозапись. " +
                "Назначить роль можно кнопкой в верхней части вкладки «Набор» или в «Настройки» → «Телефон и SIM».",
            keywords = listOf("по умолчанию", "телефон", "роль", "ROLE_DIALER", "разрешение", "звонки")
        ),
        PharosGuideItem(
            id = "t9_search",
            title = "Поиск T9 (кириллица и латиница)",
            body = "Набирайте цифры на клавиатуре, чтобы быстро находить контакты по имени на русском и английском языках " +
                "или по цифрам номера. Переключать раскладку не нужно.",
            keywords = listOf("t9", "поиск", "клавиатура", "кириллица", "латиница", "контакты", "цифры")
        ),
        PharosGuideItem(
            id = "dual_sim",
            title = "Работа с двумя SIM-картами",
            body = "Если в устройстве установлены две SIM-карты, выберите основную в «Настройки» → «Телефон и SIM» " +
                "или переключите её прямо на экране набора. В журнале вызовов можно выбрать нужную SIM для обратного звонка.",
            keywords = listOf("sim", "две sim", "dual-sim", "выбор sim", "оператор")
        )
    )
)

private fun callRecordingSectionEn() = PharosGuideSection(
    id = "call_recording",
    title = "Call recording",
    summary = "Compare standard non-root, Shizuku, and root capture",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_modes_comparison",
            title = "How capture modes compare",
            body = "Modern versions of Android restrict direct telephony downlink audio on ordinary apps. " +
                "That does not mean call recording stops working: PharosDialer supports standard non-root capture " +
                "out of the box, with optional Shizuku or root bridges for devices where you want privileged line access.",
            keywords = listOf(
                "recording", "record", "non-root", "standard", "shizuku", "root",
                "VOICE_RECOGNITION", "VOICE_COMMUNICATION", "MIC", "DEFAULT",
                "speakerphone", "downlink", "capture", "audio"
            ),
            table = PharosGuideTable(
                headers = listOf("Mode", "Requirements", "How capture works", "Status & caveats"),
                rows = listOf(
                    listOf(
                        "Standard (non-root, neither Root nor Shizuku)",
                        "Microphone permission only. No root, no extra apps.",
                        "Android blocks direct telephony downlink on modern builds, so recording STILL works via the fallback chain: VOICE_RECOGNITION → VOICE_COMMUNICATION → MIC → DEFAULT, plus optional auto-speakerphone assist.",
                        "Far-end voice loudness depends on device acoustics, microphone placement, and speakerphone volume. Wired or Bluetooth headsets may attenuate or silence the other side. Test with the 10-second audio check first."
                    ),
                    listOf(
                        "Shizuku (optional)",
                        "Shizuku app installed, bridge service started, and permission granted to PharosDialer.",
                        "Acts as a permission bridge for privileged audio capture without unlocking full root access, on devices and system software that allow it.",
                        "If you install the Shizuku app without starting the bridge service (or without authorizing PharosDialer), it is shown as awaiting permission and PharosDialer automatically falls back to standard non-root capture."
                    ),
                    listOf(
                        "Root (optional, NOT required)",
                        "Rooted device with capture permission granted to PharosDialer.",
                        "Uses direct privileged voice-call line capture where device hardware and system software support it.",
                        "Completely optional and never required. If root is absent, denied, or blocked by hardware, PharosDialer cleanly uses standard non-root recording instead."
                    )
                ),
                caption = "Scroll horizontally to see every column."
            ),
            callout = PharosGuideCallout(
                title = "Call recording legal notice",
                body = "In many countries and jurisdictions, recording phone calls without the other party's consent or prior notice is restricted or illegal. " +
                    "Check the rules that apply to both participants before recording, and use call recording strictly at your own risk and responsibility. " +
                    "An optional notice tone is available in Recording & diagnostics.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun callRecordingSectionRu() = PharosGuideSection(
    id = "call_recording",
    title = "Запись звонков",
    summary = "Сравнение обычной записи без root, Shizuku и root",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_modes_comparison",
            title = "Сравнение режимов захвата звука",
            body = "Современные версии Android ограничивают прямой доступ к голосовой линии для обычных приложений. " +
                "При этом запись всё равно работает без root и сторонних программ: PharosDialer использует резервную " +
                "цепочку аудиоисточников, а Shizuku и root доступны как необязательные варианты.",
            keywords = listOf(
                "запись", "без root", "обычный", "стандартный", "shizuku", "root",
                "VOICE_RECOGNITION", "VOICE_COMMUNICATION", "MIC", "DEFAULT",
                "громкая связь", "линия", "звук", "микрофон"
            ),
            table = PharosGuideTable(
                headers = listOf("Режим", "Что нужно", "Как работает запись", "Особенности и статус"),
                rows = listOf(
                    listOf(
                        "Стандартный без root (нет ни Root, ни Shizuku)",
                        "Только разрешение на микрофон. Без root и дополнительных приложений.",
                        "Android блокирует прямой захват линии на новых версиях, но запись ВСЁ РАВНО работает через цепочку источников: VOICE_RECOGNITION → VOICE_COMMUNICATION → MIC → DEFAULT, с опциональным автовключением громкой связи.",
                        "Громкость собеседника зависит от акустики телефона, расположения микрофона и громкой связи. В проводной или Bluetooth-гарнитуре голос собеседника может быть тихим или отсутствовать. Проверьте устройство 10-секундным тестом."
                    ),
                    listOf(
                        "Shizuku (необязательно)",
                        "Установленное приложение Shizuku, запущенный мост и выданное разрешение для PharosDialer.",
                        "Работает как мост для расширенного захвата звука без получения полного root-доступа, если устройство и система это поддерживают.",
                        "Если установить Shizuku, но не запустить сам мост (или не выдать разрешение), режим отобразится как ожидающий доступа, и приложение автоматически вернётся к стандартной записи без root."
                    ),
                    listOf(
                        "Root (необязательно, НЕ требуется)",
                        "Устройство с root-доступом и выданным разрешением на захват для PharosDialer.",
                        "Использует прямой привилегированный захват голосовой линии там, где это поддерживается железом и прошивкой.",
                        "Не является обязательным требованием. Если root отсутствует, не выдан или ограничен железом, PharosDialer автоматически использует обычный режим без root."
                    )
                ),
                caption = "Прокрутите таблицу в сторону, чтобы увидеть все столбцы."
            ),
            callout = PharosGuideCallout(
                title = "Правовое предупреждение о записи",
                body = "Во многих странах и юрисдикциях запись звонков без согласия или предварительного предупреждения собеседника ограничена или запрещена законом. " +
                    "Перед записью проверьте правила, действующие для обоих участников, и используйте эту функцию строго на свой страх и риск и под свою ответственность. " +
                    "В разделе «Запись и диагностика» можно включить короткий звуковой сигнал начала записи.",
                tone = PharosCalloutTone.CAUTION
            )
        )
    )
)

private fun rulesAndDiagnosticsSectionEn() = PharosGuideSection(
    id = "rules_and_diagnostics",
    title = "Rules & diagnostics",
    summary = "Automatic recording filters and the 10-second live audio check",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_rules",
            title = "Automatic recording modes & rules",
            body = "Choose between Manual only, All calls, Unknown numbers only, ALLOWLIST_ONLY (record only numbers you add to the list), " +
                "and EXCEPT_DENYLIST (record every call except excluded numbers). Open Settings → Call recording → Recording rules " +
                "to manage your allowlist or denylist.",
            keywords = listOf("rules", "auto", "automatic", "ALLOWLIST_ONLY", "EXCEPT_DENYLIST", "allowlist", "denylist", "unknown")
        ),
        PharosGuideItem(
            id = "audio_diagnostics",
            title = "10-second audio source check & formats",
            body = "Open Recording & diagnostics to run a live 10-second probe across Voice communication, Voice recognition, and Microphone. " +
                "No audio is saved during the check. You can also choose M4A (broad compatibility), Opus (compact speech files on Android 10+), " +
                "or WAV (uncompressed PCM).",
            keywords = listOf("diagnostic", "probe", "test", "10-second", "m4a", "opus", "wav", "format", "speakerphone")
        )
    )
)

private fun rulesAndDiagnosticsSectionRu() = PharosGuideSection(
    id = "rules_and_diagnostics",
    title = "Правила и диагностика",
    summary = "Фильтры автозаписи и 10-секундная проверка микрофона",
    initiallyExpanded = true,
    items = listOf(
        PharosGuideItem(
            id = "recording_rules",
            title = "Режимы автозаписи и списки правил",
            body = "Доступны режимы: вручную, все вызовы, только неизвестные номера, ALLOWLIST_ONLY (записывать только добавленные номера) " +
                "и EXCEPT_DENYLIST (записывать все вызовы, кроме исключённых). Управлять списками можно в «Настройки» → «Запись разговоров» → «Правила записи».",
            keywords = listOf("правила", "автозапись", "ALLOWLIST_ONLY", "EXCEPT_DENYLIST", "белый список", "чёрный список", "неизвестные")
        ),
        PharosGuideItem(
            id = "audio_diagnostics",
            title = "10-секундная проверка звука и форматы",
            body = "В разделе «Запись и диагностика» можно запустить 10-секундную проверку трёх аудиоисточников: голосовая связь, " +
                "распознавание речи и микрофон. Во время теста аудио не сохраняется. Для записей доступны форматы M4A (совместимый), " +
                "Opus (компактный для речи на Android 10+) и WAV (без сжатия).",
            keywords = listOf("диагностика", "проверка", "тест", "m4a", "opus", "wav", "формат", "громкая связь")
        )
    )
)

private fun storageAndRetentionSectionEn() = PharosGuideSection(
    id = "storage_and_retention",
    title = "Storage & retention",
    summary = "On-device encryption, auto-purge periods, notes, and starred calls",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "encrypted_local_storage",
            title = "Encrypted local storage",
            body = "Call recordings are stored encrypted on this device and are decrypted only inside PharosDialer when you play or share them. " +
                "Recordings are never uploaded automatically.",
            keywords = listOf("encrypted", "storage", "local", "security", "playback", "share", "private")
        ),
        PharosGuideItem(
            id = "auto_purge_retention",
            title = "Auto-purge retention",
            body = "In Recording & diagnostics → Retention, pick Keep forever, 30 days, 90 days, or 180 days. " +
                "Deleting a recording manually wipes and removes the encrypted file permanently from this device.",
            keywords = listOf("retention", "purge", "auto-purge", "delete", "30 days", "90 days", "180 days", "forever")
        ),
        PharosGuideItem(
            id = "notes_and_stars",
            title = "Notes, stars, and filtering",
            body = "Inside the recording player, add private call notes or star important conversations. " +
                "Use search, filter chips, and sorting (Newest, Longest, Largest) on the Recordings tab to find them quickly.",
            keywords = listOf("notes", "star", "starred", "filter", "sort", "search")
        )
    )
)

private fun storageAndRetentionSectionRu() = PharosGuideSection(
    id = "storage_and_retention",
    title = "Хранение и очистка",
    summary = "Локальное шифрование, сроки хранения, заметки и избранное",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "encrypted_local_storage",
            title = "Зашифрованное хранение на устройстве",
            body = "Записи разговоров хранятся на устройстве в зашифрованном виде и расшифровываются только внутри PharosDialer " +
                "при воспроизведении или отправке. Автоматической загрузки в облако нет.",
            keywords = listOf("шифрование", "хранение", "локально", "безопасность", "плеер", "поделиться")
        ),
        PharosGuideItem(
            id = "auto_purge_retention",
            title = "Автоочистка по сроку хранения",
            body = "В «Запись и диагностика» → «Хранение записей» выберите бессрочное хранение, 30, 90 или 180 дней. " +
                "Ручное удаление безвозвратно стирает зашифрованный файл с устройства.",
            keywords = listOf("хранение", "автоочистка", "удаление", "30 дней", "90 дней", "180 дней", "бессрочно")
        ),
        PharosGuideItem(
            id = "notes_and_stars",
            title = "Заметки, избранное и сортировка",
            body = "В плеере можно добавить заметку к разговору или отметить запись звездой. " +
                "На вкладке «Записи» работают поиск, фильтры и сортировка (новые, длинные, крупные).",
            keywords = listOf("заметки", "избранное", "фильтр", "сортировка", "поиск")
        )
    )
)

private fun blocklistAndSpeedDialSectionEn() = PharosGuideSection(
    id = "blocklist_speed_dial",
    title = "Blocklist & speed dial",
    summary = "Screen unwanted calls with rules and assign quick-dial keys 1–9",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "blocklist_screening",
            title = "Call screening & blocklist",
            body = "Create exact number, prefix, or wildcard mask rules (* for any digits, ? for one digit) to reject unwanted callers. " +
                "You can also block hidden numbers, add allowlist exceptions that override block rules, test any number in the rule tester, " +
                "and import or export rules as a JSON file.",
            keywords = listOf("blocklist", "spam", "screening", "mask", "prefix", "hidden", "allowlist", "import", "export")
        ),
        PharosGuideItem(
            id = "speed_dial",
            title = "Speed dial (keys 1–9)",
            body = "Assign up to 9 contacts to keypad keys 1–9 in Settings → Phone & SIM → Speed dial or from the keypad. " +
                "Long-press a key to dial the assigned number immediately.",
            keywords = listOf("speed dial", "quick dial", "keys", "long press", "1-9", "shortcut")
        )
    )
)

private fun blocklistAndSpeedDialSectionRu() = PharosGuideSection(
    id = "blocklist_speed_dial",
    title = "Чёрный список и набор",
    summary = "Фильтрация нежелательных вызовов и клавиши быстрого набора 1–9",
    initiallyExpanded = false,
    items = listOf(
        PharosGuideItem(
            id = "blocklist_screening",
            title = "Фильтрация и чёрный список",
            body = "Добавляйте правила по точному номеру, префиксу или маске (* — любые цифры, ? — одна цифра). " +
                "Можно блокировать скрытые номера, задавать разрешённые исключения, проверять номера во встроенном тестере, " +
                "а также импортировать и экспортировать правила в файл JSON.",
            keywords = listOf("чёрный список", "спам", "фильтр", "маска", "префикс", "скрытые", "исключения", "импорт", "экспорт")
        ),
        PharosGuideItem(
            id = "speed_dial",
            title = "Быстрый набор (клавиши 1–9)",
            body = "Назначьте до 9 контактов на клавиши 1–9 в «Настройки» → «Телефон и SIM» → «Быстрый набор». " +
                "Удерживайте клавишу на экране набора, чтобы сразу позвонить.",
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
            body = "Back up your speed dial slots and screening rules to a folder you choose on your device, protected by your passphrase. " +
                "PharosDialer does not store your passphrase and cannot recover it if forgotten.",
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
            body = "Сохраняйте быстрый набор и правила фильтрации в выбранную папку на устройстве под защитой вашей парольной фразы. " +
                "Приложение не хранит парольную фразу и не сможет её восстановить при утере.",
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
