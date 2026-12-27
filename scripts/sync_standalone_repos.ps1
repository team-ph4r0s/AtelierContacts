<#
.SYNOPSIS
    Stages and synchronizes the 7 standalone Pharos Suite repositories under team-ph4r0s.

.DESCRIPTION
    Builds one clean standalone repository at a time inside $env:TEMP\pharos-stage-<RepoName>,
    generates tailored settings.gradle, GitHub Actions CI workflow (from
    scripts/templates/standalone_android_ci.yml), bilingual README.md (RU + EN), copies
    curated screenshots and Fastlane metadata, verifies no sensitive files are staged,
    creates the public GitHub repository if missing, pushes main, and always deletes the
    temporary staging directory in a finally block.

.PARAMETER RepoFilter
    Optional standalone repository name (for example "PharosContacts") to sync only one repo.

.PARAMETER ScreenshotsDir
    Optional directory containing screenshots to stage (defaults to docs\screenshots inside the monorepo).

.PARAMETER DryRun
    Stages, validates, and prints planned repository actions without creating repos or pushing.

.PARAMETER SkipCreate
    Skips calling "gh repo create" when a target repository does not yet exist on GitHub.
#>

[CmdletBinding()]
param(
    [string]$RepoFilter = "",
    [string]$ScreenshotsDir = "",
    [switch]$DryRun,
    [switch]$SkipCreate
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

# Resolve paths outside param() for Windows PowerShell 5.1 compatibility
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent $ScriptDir
$OrgName = "team-ph4r0s"
$OriginalRepoUrl = "https://github.com/team-ph4r0s/PharosSuite"
$DonationUrl = "https://app.lava.top/pharosteam"
$SigningCertSha256 = "C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED"
$TemplatePath = Join-Path $ScriptDir "templates\standalone_android_ci.yml"
$DefaultScreenshotsDir = Join-Path $RepoRoot "docs\screenshots"
if ([string]::IsNullOrWhiteSpace($ScreenshotsDir)) {
    $ScreenshotsDir = $DefaultScreenshotsDir
}
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

$ExcludedDirNames = @(
    "build",
    ".gradle",
    ".kotlin",
    ".idea",
    ".cxx",
    "captures",
    "out",
    "signing"
)

$SensitiveFilePatterns = @(
    "^local\.properties$",
    "^\.env($|\.)",
    "\.(jks|keystore|p12|pem|key)$"
)

$SharedCoreModules = @(
    "design",
    "common",
    "crypto",
    "sync",
    "interop"
)

$RootFilesToCopy = @(
    "build.gradle",
    "gradle.properties",
    "gradlew",
    "gradlew.bat",
    "LICENSE",
    "NOTICE",
    "PRIVACY_POLICY.md",
    "SECURITY_AUDIT.md",
    "CONTRIBUTING.md",
    "CHANGELOG.md",
    ".gitignore"
)

$ScaffoldRootFiles = @(
    "LICENSE",
    "NOTICE",
    "PRIVACY_POLICY.md",
    "CONTRIBUTING.md",
    ".gitignore"
)

$OrgAccountsLine = "@team-ph4r0s, @ph4r0s-team"
$DevelopersLine = "@Johnny-Wickky, @bezpaniki-arch, @ghostoftheeleven"

$Repositories = @(
    [pscustomobject]@{
        Name              = "PharosContacts"
        Module            = "app-contacts"
        ShortName         = "contacts"
        PackageId         = "team.pharos.contacts"
        AccentHex         = "1D5BD6"
        AccentLabel       = "COBALT"
        PrimaryScreenshot = "contacts-light.png"
        PrimaryCaptionRu  = "Список контактов (светлая тема)"
        PrimaryCaptionEn  = "Contacts list (light theme)"
        ExtraScreenshots  = @(
            @{ Source = "contacts-birthdays.png"; Target = "contacts-birthdays.png"; CaptionRu = "Дни рождения"; CaptionEn = "Birthdays" },
            @{ Source = "contacts-transfer.png"; Target = "contacts-transfer.png"; CaptionRu = "Импорт, экспорт и копии"; CaptionEn = "Import, export and backups" }
        )
        Description       = "Open-source offline-first Android contacts app with duplicate cleanup, vCard, QR sharing, and opt-in E2EE sync."
        TaglineRu         = "Открытая адресная книга для Android: работа офлайн, ноль телеметрии, добровольная E2EE-синхронизация"
        TaglineEn         = "Open-source Android contacts app: offline-first core, zero telemetry, opt-in E2EE sync"
        SummaryRu         = "PharosContacts — автономный менеджер контактов из открытого пакета Pharos Suite. Приложение работает полностью локально без сервисов Google, без рекламы, аналитики и crash-репортеров. Все данные хранятся на устройстве; сквозная шифрованная синхронизация доступна только в редакции standard и включается вручную."
        SummaryEn         = "PharosContacts is a standalone contacts manager from the open-source Pharos Suite. It runs fully locally without Google Play Services, ads, analytics, or crash reporting SDKs. Data stays on your device; end-to-end encrypted sync is available only in the standard edition and is off by default."
        FeaturesRu        = @(
            "Поиск по имени, телефону, заметкам и тегам с RU/EN-транслитерацией",
            "Кластеризация дубликатов и очередь очистки адресной книги",
            "Идемпотентная синхронизация дней рождения с календарём",
            "Импорт и экспорт UTF-8 vCard, QR-обмен контактами, импорт с SIM",
            "Корзина с отменой действий и виджеты избранного / быстрого контакта",
            "Шифрованный vault (контейнеры PHAR02 / совместимость с ATEL01)"
        )
        FeaturesEn        = @(
            "Search across names, numbers, notes, and tags with RU/EN transliteration",
            "Duplicate clustering and address book cleanup queue",
            "Idempotent birthday sync with calendar",
            "UTF-8 vCard import/export, QR contact sharing, and SIM import",
            "Trash with undo support and favorites / quick-contact home widgets",
            "Encrypted vault (PHAR02 container format, ATEL01 read compatibility)"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosDialer"
        Module            = "app-dialer"
        ShortName         = "dialer"
        PackageId         = "team.pharos.dialer"
        AccentHex         = "0B7550"
        AccentLabel       = "EMERALD"
        PrimaryScreenshot = "dialer-keypad.png"
        PrimaryCaptionRu  = "Клавиатура T9 (светлая тема)"
        PrimaryCaptionEn  = "T9 keypad (light theme)"
        ExtraScreenshots  = @(
            @{ Source = "dialer-recents.png"; Target = "dialer-recents.png"; CaptionRu = "Журнал вызовов"; CaptionEn = "Call history" },
            @{ Source = "dialer-recordings.png"; Target = "dialer-recordings.png"; CaptionRu = "Записи звонков"; CaptionEn = "Call recordings" }
        )
        Description       = "Open-source offline-first Android dialer with RU/EN T9 keypad, call screening, blocklist, and opt-in 3-tier call recording."
        TaglineRu         = "Открытая звонилка для Android с кириллическим/латинским T9, фильтрацией вызовов и нулём телеметрии"
        TaglineEn         = "Open-source Android dialer with Cyrillic/Latin T9 keypad, call screening, and zero telemetry"
        SummaryRu         = "PharosDialer — автономное приложение телефона из открытого пакета Pharos Suite. Работает как звонилка по умолчанию, включает двуязычный T9-поиск, чёрный список, фильтрацию вызовов и зашифрованное хранилище записей. Запись звонков выключена по умолчанию; пользователь обязан соблюдать применимое законодательство о согласии на запись."
        SummaryEn         = "PharosDialer is a standalone phone app from the open-source Pharos Suite. It works as a default dialer with bilingual T9 lookup, call blocklist, screening, and an encrypted recordings vault. Call recording is disabled by default; users must follow applicable call-recording consent laws."
        FeaturesRu        = @(
            "Клавиатура с T9-поиском (кириллица и латиница) и быстрый набор",
            "Журнал звонков, экран активного вызова и режим звонилки по умолчанию",
            "Фильтрация входящих вызовов (PharosCallScreeningService) и чёрный список",
            "Трёхуровневая запись звонков: стандартные источники ОС, системный/OEM/root-путь при явном включении, громкая связь и ручной SAF-импорт",
            "Зашифрованное хранилище записей и экран диагностики",
            "Полная локальная работа в редакции offline без сетевых разрешений"
        )
        FeaturesEn        = @(
            "Bilingual T9 keypad (Cyrillic and Latin) with speed dial",
            "Call history, in-call screen, and default dialer role support",
            "Call screening (PharosCallScreeningService) and local blocklist",
            "Three-tier call recording: standard Android audio sources, optional system/OEM/root path, and speakerphone or manual SAF import",
            "Encrypted recordings vault and audio diagnostics screen",
            "Fully local operation in the offline edition with zero network permissions"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosMessages"
        Module            = "app-messages"
        ShortName         = "messages"
        PackageId         = "team.pharos.messages"
        AccentHex         = "2563EB"
        AccentLabel       = "BLUE"
        PrimaryScreenshot = "messages-spam.png"
        PrimaryCaptionRu  = "Фильтры спама и карантин"
        PrimaryCaptionEn  = "Spam filters and quarantine"
        ExtraScreenshots  = @(
            @{ Source = "messages-threads.png"; Target = "messages-threads.png"; CaptionRu = "Список диалогов"; CaptionEn = "Conversations list" },
            @{ Source = "messages-help.png"; Target = "messages-help.png"; CaptionRu = "Справка и руководство"; CaptionEn = "Help and guide" }
        )
        Description       = "Open-source offline-first Android SMS/MMS messaging app with Dual-SIM, local OTP extraction, offline link inspection, and opt-in E2EE sync."
        TaglineRu         = "Открытое приложение SMS/MMS для Android: Dual-SIM, локальные OTP-коды, проверка ссылок и ноль телеметрии"
        TaglineEn         = "Open-source Android SMS/MMS app: Dual-SIM, local OTP extraction, offline link inspector, zero telemetry"
        SummaryRu         = "PharosMessages — автономное приложение для SMS/MMS из открытого пакета Pharos Suite. Работает как приложение сообщений по умолчанию без рекламы, трекеров и облачной фильтрации: извлечение OTP-кодов, скрытие на экране блокировки, инспектор ссылок и правила спама выполняются локально на устройстве."
        SummaryEn         = "PharosMessages is a standalone SMS/MMS messaging app from the open-source Pharos Suite. It works as a default messaging app with zero ads, trackers, or cloud scanning: OTP extraction, lock-screen redaction, link inspection, and spam quarantine all run locally on the device."
        FeaturesRu        = @(
            "Роль приложения SMS/MMS по умолчанию и поддержка Dual-SIM",
            "Локальное извлечение одноразовых кодов (OTP) с быстрым копированием",
            "Скрытие текстов и кодов в уведомлениях на экране блокировки",
            "Офлайн-инспектор ссылок перед открытием в браузере",
            "Подсчёт сегментов GSM-7 и UCS-2 при вводе сообщений",
            "Локальные правила спама и карантин нежелательных диалогов",
            "Межприложенное действие «Создать заметку» в PharosNotes через :core:interop",
            "Шифрованные резервные копии PHAR02, добровольная E2EE-синхронизация и Zero-PII проверка обновлений (standard)"
        )
        FeaturesEn        = @(
            "Default SMS/MMS role handler with Dual-SIM support",
            "On-device OTP code extraction with one-tap copy",
            "Lock-screen notification redaction for sensitive messages and codes",
            "Offline link inspector before opening URLs in a browser",
            "Real-time GSM-7 and UCS-2 message segment counter",
            "Local spam rules and quarantine folder",
            "Cross-app Create note action targeting PharosNotes via :core:interop",
            "Encrypted PHAR02 backups, opt-in E2EE sync, and zero-PII update checker (standard)"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosCalendar"
        Module            = "app-calendar"
        ShortName         = "calendar"
        PackageId         = "team.pharos.calendar"
        AccentHex         = "0B7A8C"
        AccentLabel       = "TEAL"
        PrimaryScreenshot = "calendar-month.png"
        PrimaryCaptionRu  = "Представление месяца (светлая тема)"
        PrimaryCaptionEn  = "Month view (light theme)"
        ExtraScreenshots  = @(
            @{ Source = "calendar-agenda.png"; Target = "calendar-agenda.png"; CaptionRu = "Повестка"; CaptionEn = "Agenda view" },
            @{ Source = "calendar-grid.png"; Target = "calendar-grid.png"; CaptionRu = "Временная сетка"; CaptionEn = "Time grid" }
        )
        Description       = "Open-source offline-first Android calendar with RFC 5545 (.ics), RU/EN natural-language entry, widgets, and opt-in E2EE sync."
        TaglineRu         = "Открытый календарь для Android: RFC 5545 (.ics), быстрый ввод RU/EN, ноль телеметрии"
        TaglineEn         = "Open-source Android calendar: RFC 5545 (.ics), RU/EN quick entry, zero telemetry"
        SummaryRu         = "PharosCalendar — автономный календарь и планировщик из открытого пакета Pharos Suite. Поддерживает импорт и экспорт .ics (RFC 5545), повторяющиеся события, быстрый ввод на русском и английском языках, поиск свободных окон и виджеты. Никакой рекламы, трекеров и обязательных облаков."
        SummaryEn         = "PharosCalendar is a standalone calendar and planner from the open-source Pharos Suite. It supports RFC 5545 (.ics) import/export, recurring events, Russian and English natural-language quick entry, free-slot finder, and home screen widgets without ads, trackers, or mandatory cloud accounts."
        FeaturesRu        = @(
            "Представления «Повестка», «Месяц», временная сетка и годовая тепловая карта",
            "Кодек RFC 5545 (.ics) и движок повторяющихся событий",
            "Быстрый ввод событий на естественном языке (RU/EN)",
            "Поиск свободных окон и локальные напоминания",
            "Виджеты повестки и компактного месяца",
            "Локальные резервные копии и добровольная E2EE-синхронизация (standard)"
        )
        FeaturesEn        = @(
            "Agenda, month, time grid, and year heatmap views",
            "RFC 5545 (.ics) codec and recurring event engine",
            "Natural-language quick event entry in Russian and English",
            "Free-slot finder and local reminders",
            "Agenda and compact month home screen widgets",
            "Local encrypted backups and opt-in E2EE sync (standard edition)"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosNotes"
        Module            = "app-notes"
        ShortName         = "notes"
        PackageId         = "team.pharos.notes"
        AccentHex         = "9C580C"
        AccentLabel       = "AMBER"
        PrimaryScreenshot = "notes-dark.png"
        PrimaryCaptionRu  = "Список заметок (тёмная тема)"
        PrimaryCaptionEn  = "Notes list (dark theme)"
        ExtraScreenshots  = @(
            @{ Source = "notes-notebooks.png"; Target = "notes-notebooks.png"; CaptionRu = "Блокноты"; CaptionEn = "Notebooks" },
            @{ Source = "notes-archive.png"; Target = "notes-archive.png"; CaptionRu = "Архив заметок"; CaptionEn = "Notes archive" }
        )
        Description       = "Open-source offline-first Android Markdown notes with FTS4 search, wikilinks graph, locked notes, sketches, and local export."
        TaglineRu         = "Открытые заметки для Android: Markdown, FTS4-поиск, вики-ссылки, закрытые заметки и ноль телеметрии"
        TaglineEn         = "Open-source Android notes: Markdown, FTS4 search, wikilinks, locked notes, and zero telemetry"
        SummaryRu         = "PharosNotes — автономное приложение для заметок и базы знаний из открытого пакета Pharos Suite. Все заметки хранятся локально в базе данных с полнотекстовым поиском FTS4, поддерживают вики-ссылки, историю ревизий, наброски, голосовые заметки и шифрование закрытых записей."
        SummaryEn         = "PharosNotes is a standalone notes and knowledge app from the open-source Pharos Suite. Notes are stored locally with FTS4 full-text search, wikilinks and backlinks, revision history, canvas sketches, voice memos, and encryption for locked notes."
        FeaturesRu        = @(
            "Полнотекстовый поиск Room FTS4 (UNICODE61) по заметкам",
            "Markdown-блоки, таблицы, шаблоны и история ревизий",
            "Вики-ссылки с обратными ссылками и графом связей с настраиваемыми цветными рёбрами",
            "Создание заметок из PharosContacts, PharosDialer, PharosMessages и PharosCalendar",
            "Наброски (canvas), голосовые заметки и вложения",
            "Шифрование закрытых заметок и блокноты",
            "Экспорт в Markdown (YAML frontmatter), plain text, автономный HTML5 (без JS), ZIP и A4 PDF"
        )
        FeaturesEn        = @(
            "Room FTS4 (UNICODE61) full-text search across notes",
            "Markdown blocks, tables, templates, and revision history",
            "Wikilinks with backlinks and relationship graph with configurable colored links",
            "Cross-app note creation from PharosContacts, PharosDialer, PharosMessages, and PharosCalendar",
            "Canvas sketches, voice memos, and file attachments",
            "Encryption for locked notes and notebook organization",
            "Export to Markdown (YAML frontmatter), plain text, self-contained HTML5 (no JS), ZIP, and A4 PDF"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosClock"
        Module            = "app-clock"
        ShortName         = "clock"
        PackageId         = "team.pharos.clock"
        AccentHex         = "3B4FD8"
        AccentLabel       = "INDIGO"
        PrimaryScreenshot = "clock-alarms.png"
        PrimaryCaptionRu  = "Будильники (светлая тема)"
        PrimaryCaptionEn  = "Alarms (light theme)"
        ExtraScreenshots  = @(
            @{ Source = "clock-timers.png"; Target = "clock-timers.png"; CaptionRu = "Таймеры"; CaptionEn = "Timers" },
            @{ Source = "clock-stopwatch.png"; Target = "clock-stopwatch.png"; CaptionRu = "Секундомер"; CaptionEn = "Stopwatch" }
        )
        Description       = "Open-source offline-first Android clock with alarms, dismiss challenges, boot reschedule, world clock, timers, and stopwatch."
        TaglineRu         = "Открытые часы для Android: будильники с задачами, мировое время, таймеры и секундомер без рекламы"
        TaglineEn         = "Open-source Android clock: alarms with dismiss tasks, world clock, timers, and stopwatch"
        SummaryRu         = "PharosClock — автономное приложение времени из открытого пакета Pharos Suite. Включает надёжные будильники с восстановлением после перезагрузки, задачами на выключение и нарастанием громкости, мировое время, таймеры и секундомер. Работает без рекламы, сети и телеметрии."
        SummaryEn         = "PharosClock is a standalone time utility from the open-source Pharos Suite. It includes reliable alarms with boot rescheduling, dismiss tasks, and crescendo volume, plus world clock, timers, and stopwatch — with zero ads, zero network dependency in offline mode, and zero telemetry."
        FeaturesRu        = @(
            "Будильники с повтором по дням недели и нарастанием громкости",
            "Задачи на выключение будильника",
            "Восстановление расписания будильников после перезагрузки устройства",
            "Мировое время с выбранными часовыми поясами",
            "Параллельные таймеры и секундомер",
            "Редакция offline без разрешений INTERNET, ACCESS_NETWORK_STATE и USE_EXACT_ALARM"
        )
        FeaturesEn        = @(
            "Alarms with weekday repeat schedules and crescendo volume",
            "Configurable dismiss tasks to confirm wake-up",
            "Automatic alarm rescheduling after device reboot",
            "World clock with customizable time zones",
            "Multiple timers and precision stopwatch",
            "Offline edition built without INTERNET, ACCESS_NETWORK_STATE, or USE_EXACT_ALARM"
        )
        IsScaffoldOnly    = $false
    },
    [pscustomobject]@{
        Name              = "PharosFiles"
        Module            = "app-files"
        ShortName         = "files"
        PackageId         = "team.pharos.files"
        AccentHex         = "334155"
        AccentLabel       = "SLATE"
        PrimaryScreenshot = "files-browse.png"
        PrimaryCaptionRu  = "Браузер файлов (светлая тема)"
        PrimaryCaptionEn  = "File browser (light theme)"
        ExtraScreenshots  = @(
            @{ Source = "files-vault.png"; Target = "files-vault.png"; CaptionRu = "Хранилище .phvault"; CaptionEn = ".phvault vault" },
            @{ Source = "files-remote.png"; Target = "files-remote.png"; CaptionRu = "Удалённые подключения"; CaptionEn = "Remote connections" }
        )
        Description       = "Open-source offline-first Android file manager with multi-tab browsing, ZIP/TAR archives, .phvault inspection, and checksums."
        TaglineRu         = "Открытый файловый менеджер для Android: вкладки, архивы ZIP/TAR, .phvault и контрольные суммы"
        TaglineEn         = "Open-source Android file manager: multi-tab browsing, ZIP/TAR archives, .phvault, and checksums"
        SummaryRu         = "PharosFiles — автономный файловый менеджер из открытого пакета Pharos Suite. Поддерживает несколько вкладок, безопасную работу с архивами ZIP и TAR, просмотр содержимого зашифрованных контейнеров .phvault и вычисление контрольных сумм SHA-256 и SHA-512."
        SummaryEn         = "PharosFiles is a standalone file manager from the open-source Pharos Suite. It provides multi-tab browsing, path-safe ZIP and TAR archive operations, encrypted .phvault container inspection, and SHA-256 / SHA-512 checksum verification."
        FeaturesRu        = @(
            "Многовкладочный локальный браузер файлов с поиском и сортировкой",
            "Работа с архивами ZIP и TAR с защитой от выхода за пределы каталога",
            "Удалённые протоколы в редакции standard: SFTP, FTPS, FTP, WebDAV и SMB с SSH-ключами и проверкой хоста TOFU (полностью исключены в offline)",
            "Инспекция зашифрованных контейнеров .phvault (PHAR02)",
            "Вычисление и проверка контрольных сумм SHA-256 и SHA-512",
            "Лёгкий интерфейс без встроенной рекламы и аналитики",
            "Полная автономная работа в редакции offline без сетевых разрешений и библиотек jsch, smbj, bcprov"
        )
        FeaturesEn        = @(
            "Multi-tab local file browser with search and sorting",
            "ZIP and TAR archive handling with path-traversal protection",
            "Remote protocols in standard edition: SFTP, FTPS, FTP, WebDAV, and SMB with SSH keys and TOFU host verification (omitted in offline)",
            "Inspection of encrypted .phvault (PHAR02) containers",
            "SHA-256 and SHA-512 checksum calculation and verification",
            "Clean interface with zero ads or analytics SDKs",
            "Fully local operation in the offline edition with zero network permissions and no jsch, smbj, or bcprov libraries"
        )
        IsScaffoldOnly    = $false
    }
)

function Write-Utf8NoBom {
    param(
        [Parameter(Mandatory = $true)][string]$Path,
        [Parameter(Mandatory = $true)][string]$Content
    )
    $parent = Split-Path -Parent $Path
    if ($parent -and -not (Test-Path -LiteralPath $parent)) {
        New-Item -ItemType Directory -Path $parent -Force | Out-Null
    }
    $normalized = $Content -replace "`r`n", "`n"
    [System.IO.File]::WriteAllText($Path, $normalized, $Utf8NoBom)
}

function Test-IsSensitiveRelativePath {
    param([Parameter(Mandatory = $true)][string]$RelativePath)
    $posix = $RelativePath -replace "\\", "/"
    if ($posix -match "(^|/)signing/") {
        return $true
    }
    $leaf = [System.IO.Path]::GetFileName($posix)
    foreach ($pattern in $SensitiveFilePatterns) {
        if ($leaf -match $pattern) {
            return $true
        }
    }
    return $false
}

function Copy-FilteredDirectory {
    param(
        [Parameter(Mandatory = $true)][string]$SourceDir,
        [Parameter(Mandatory = $true)][string]$DestinationDir
    )
    if (-not (Test-Path -LiteralPath $SourceDir)) {
        throw "Source directory not found: $SourceDir"
    }
    $resolvedSource = (Get-Item -LiteralPath $SourceDir).FullName.TrimEnd("\")
    if (-not (Test-Path -LiteralPath $DestinationDir)) {
        New-Item -ItemType Directory -Path $DestinationDir -Force | Out-Null
    }

    $stack = New-Object System.Collections.Generic.Stack[string]
    $stack.Push($resolvedSource)

    while ($stack.Count -gt 0) {
        $currentDir = $stack.Pop()
        $entries = Get-ChildItem -LiteralPath $currentDir -Force

        foreach ($entry in $entries) {
            if ($entry.PSIsContainer) {
                if ($ExcludedDirNames -contains $entry.Name) {
                    continue
                }
                $relDir = $entry.FullName.Substring($resolvedSource.Length).TrimStart("\")
                $targetSubDir = Join-Path $DestinationDir $relDir
                if (-not (Test-Path -LiteralPath $targetSubDir)) {
                    New-Item -ItemType Directory -Path $targetSubDir -Force | Out-Null
                }
                $stack.Push($entry.FullName)
            }
            else {
                $relFile = $entry.FullName.Substring($resolvedSource.Length).TrimStart("\")
                if (Test-IsSensitiveRelativePath -RelativePath $relFile) {
                    Write-Warning "Skipping sensitive file: $relFile"
                    continue
                }
                $targetFile = Join-Path $DestinationDir $relFile
                $targetParent = Split-Path -Parent $targetFile
                if (-not (Test-Path -LiteralPath $targetParent)) {
                    New-Item -ItemType Directory -Path $targetParent -Force | Out-Null
                }
                [System.IO.File]::Copy($entry.FullName, $targetFile, $true)
            }
        }
    }
}

function Copy-OptionalFile {
    param(
        [Parameter(Mandatory = $true)][string]$SourcePath,
        [Parameter(Mandatory = $true)][string]$DestinationPath
    )
    if (Test-Path -LiteralPath $SourcePath) {
        $parent = Split-Path -Parent $DestinationPath
        if ($parent -and -not (Test-Path -LiteralPath $parent)) {
            New-Item -ItemType Directory -Path $parent -Force | Out-Null
        }
        [System.IO.File]::Copy($SourcePath, $DestinationPath, $true)
        return $true
    }
    return $false
}

function Remove-DirectorySafe {
    param([Parameter(Mandatory = $true)][string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) {
        return
    }
    # Clear read-only attributes inside .git/objects before removal
    Get-ChildItem -LiteralPath $Path -Recurse -Force -ErrorAction SilentlyContinue | ForEach-Object {
        if (-not $_.PSIsContainer -and ($_.Attributes -band [System.IO.FileAttributes]::ReadOnly)) {
            try {
                $_.Attributes = $_.Attributes -bxor [System.IO.FileAttributes]::ReadOnly
            }
            catch {
                # Ignore transient attribute errors during cleanup
            }
        }
    }
    Remove-Item -LiteralPath $Path -Recurse -Force
}

function Invoke-Git {
    param(
        [Parameter(Mandatory = $true)][string]$WorkingDir,
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [switch]$AllowFailure
    )
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & git -C $WorkingDir -c core.quotepath=false @Arguments 2>&1
        $exitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $prevPref
    }
    if (-not $AllowFailure -and $exitCode -ne 0) {
        $joined = ($output | Out-String).Trim()
        throw "git $($Arguments -join ' ') failed (exit $exitCode): $joined"
    }
    return [pscustomobject]@{
        ExitCode = $exitCode
        Output   = ($output | Out-String).Trim()
    }
}

function Resolve-ScreenshotSource {
    param([Parameter(Mandatory = $true)][string]$FileName)
    $primary = Join-Path $ScreenshotsDir $FileName
    if (Test-Path -LiteralPath $primary -PathType Leaf) {
        return $primary
    }
    if ($ScreenshotsDir -ne $DefaultScreenshotsDir) {
        $fallback = Join-Path $DefaultScreenshotsDir $FileName
        if (Test-Path -LiteralPath $fallback -PathType Leaf) {
            return $fallback
        }
    }
    return $null
}

function Copy-CuratedMedia {
    param(
        [Parameter(Mandatory = $true)][pscustomobject]$Repo,
        [Parameter(Mandatory = $true)][string]$StageDir
    )
    $shotDestDir = Join-Path $StageDir "docs\screenshots"
    $iconDestDir = Join-Path $StageDir "docs\assets\icons"
    $copiedGallery = New-Object System.Collections.Generic.List[pscustomobject]
    $iconRelativePath = ""

    # App launcher icon
    $monorepoIcon = Join-Path $RepoRoot ("docs\assets\icons\" + $Repo.ShortName + ".png")
    if (Copy-OptionalFile -SourcePath $monorepoIcon -DestinationPath (Join-Path $iconDestDir ($Repo.ShortName + ".png"))) {
        $iconRelativePath = "docs/assets/icons/$($Repo.ShortName).png"
        Write-Host "  [media] Copied icon $iconRelativePath"
    }

    # Primary screenshot from -ScreenshotsDir (with monorepo docs/screenshots fallback)
    $primaryTargetName = $Repo.PrimaryScreenshot
    $primarySource = Resolve-ScreenshotSource -FileName $Repo.PrimaryScreenshot
    $primaryCopied = $false
    if ($null -ne $primarySource) {
        $primaryCopied = Copy-OptionalFile -SourcePath $primarySource -DestinationPath (Join-Path $shotDestDir $primaryTargetName)
    }

    # Fallback lookup for PharosMessages logo from docs/assets/icons if primary screenshot is absent
    if (-not $primaryCopied -and $Repo.ShortName -eq "messages") {
        $iconFallback = Join-Path $RepoRoot "docs\assets\icons\messages.png"
        if (Test-Path -LiteralPath $iconFallback -PathType Leaf) {
            $primaryTargetName = "messages-logo.png"
            $primaryCopied = Copy-OptionalFile -SourcePath $iconFallback -DestinationPath (Join-Path $shotDestDir $primaryTargetName)
        }
    }

    if ($primaryCopied) {
        Write-Host "  [media] Copied primary docs/screenshots/$primaryTargetName"
        $copiedGallery.Add([pscustomobject]@{
            File      = $primaryTargetName
            CaptionRu = $Repo.PrimaryCaptionRu
            CaptionEn = $Repo.PrimaryCaptionEn
        })
    }

    # Extra optional screenshots (gracefully skipped when absent)
    foreach ($extra in $Repo.ExtraScreenshots) {
        $extraSource = Resolve-ScreenshotSource -FileName $extra.Source
        if ($null -eq $extraSource) {
            continue
        }
        $extraTarget = $extra.Target
        if (Copy-OptionalFile -SourcePath $extraSource -DestinationPath (Join-Path $shotDestDir $extraTarget)) {
            Write-Host "  [media] Copied extra docs/screenshots/$extraTarget"
            $copiedGallery.Add([pscustomobject]@{
                File      = $extraTarget
                CaptionRu = $extra.CaptionRu
                CaptionEn = $extra.CaptionEn
            })
        }
    }

    return [pscustomobject]@{
        IconPath = $iconRelativePath
        Gallery  = $copiedGallery.ToArray()
    }
}

function New-SettingsGradleContent {
    param([Parameter(Mandatory = $true)][pscustomobject]$Repo)
    $coreIncludes = ($SharedCoreModules | ForEach-Object { "':core:$_'" }) -join ", "
    return @"
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(org.gradle.api.initialization.resolve.RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = '$($Repo.Name)'

include $coreIncludes
include ':$($Repo.Module)'
"@ + "`n"
}

function New-WorkflowContent {
    param([Parameter(Mandatory = $true)][pscustomobject]$Repo)
    if ($Repo.IsScaffoldOnly) {
        return @"
name: Repository Checks

on:
  push:
    branches: [ main ]
  pull_request:
    branches: [ main ]
  workflow_dispatch:

permissions:
  contents: read

jobs:
  security:
    name: Secret-material guard
    runs-on: ubuntu-latest
    steps:
      - name: Check out source
        uses: actions/checkout@v4

      - name: Reject tracked credentials and private keys
        shell: bash
        run: |
          tracked_sensitive=`$(git ls-files | grep -E '(^|/)(signing/|local\.properties`$|\.env(`$|\.)|.*\.(jks|keystore|p12|pem|key)`$)' || true)
          if [ -n "`$tracked_sensitive" ]; then
            echo "Sensitive files are tracked:"
            echo "`$tracked_sensitive"
            exit 1
          fi
          if git grep -n -I -E 'BEGIN (RSA|EC|OPENSSH) PRIVATE KEY|ghp_[A-Za-z0-9_]+|github_pat_[A-Za-z0-9_]+|AKIA[0-9A-Z]{16}'; then
            echo "Credential-like material found in tracked text."
            exit 1
          fi
"@ + "`n"
    }

    if (-not (Test-Path -LiteralPath $TemplatePath)) {
        $message = "Missing CI workflow template: $TemplatePath"
        if ($DryRun) {
            Write-Warning "$message (continuing dry run with placeholder workflow)"
            return "# DRY-RUN PLACEHOLDER: template $TemplatePath not found`n"
        }
        throw $message
    }

    $template = [System.IO.File]::ReadAllText($TemplatePath, [System.Text.Encoding]::UTF8)
    $rendered = $template.Replace("__APP_NAME__", $Repo.Name)
    $rendered = $rendered.Replace("__MODULE_NAME__", $Repo.Module)
    $rendered = $rendered.Replace("__PACKAGE_ID__", $Repo.PackageId)
    $rendered = $rendered.Replace("__REPO_NAME__", $Repo.Name)
    return $rendered
}

function New-GalleryMarkdown {
    param(
        [Parameter(Mandatory = $true)][pscustomobject]$Repo,
        [AllowEmptyCollection()][object[]]$Gallery = @(),
        [Parameter(Mandatory = $true)][string]$Language
    )
    if ($null -eq $Gallery -or $Gallery.Count -eq 0) {
        return ""
    }

    $headers = New-Object System.Collections.Generic.List[string]
    $aligns = New-Object System.Collections.Generic.List[string]
    $cells = New-Object System.Collections.Generic.List[string]
    $imgWidth = if ($Repo.IsScaffoldOnly) { "180" } else { "220" }

    foreach ($item in $Gallery) {
        $caption = if ($Language -eq "ru") { $item.CaptionRu } else { $item.CaptionEn }
        $headers.Add($caption)
        $aligns.Add(":---:")
        $cells.Add("<img src=""docs/screenshots/$($item.File)"" width=""$imgWidth"" alt=""$($Repo.Name) - $caption"">")
    }

    $sb = New-Object System.Text.StringBuilder
    [void]$sb.AppendLine("<div align=""center"">")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("| " + ($headers -join " | ") + " |")
    [void]$sb.AppendLine("| " + ($aligns -join " | ") + " |")
    [void]$sb.AppendLine("| " + ($cells -join " | ") + " |")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("</div>")
    return $sb.ToString().TrimEnd()
}

function New-ReadmeContent {
    param(
        [Parameter(Mandatory = $true)][pscustomobject]$Repo,
        [AllowEmptyCollection()][object[]]$Gallery = @(),
        [string]$IconPath = ""
    )
    $repoUrl = "https://github.com/$OrgName/$($Repo.Name)"
    $releasesUrl = "$repoUrl/releases"
    $actionsUrl = "$repoUrl/actions"
    $standardApkUrl = "$releasesUrl/latest/download/app-$($Repo.ShortName)-standard-release.apk"
    $offlineApkUrl = "$releasesUrl/latest/download/app-$($Repo.ShortName)-offline-release.apk"
    $suiteApkUrl = "$OriginalRepoUrl/releases/latest/download/app-suite-standard-release.apk"

    $ciBadge = "https://img.shields.io/github/actions/workflow/status/$OrgName/$($Repo.Name)/android.yml?branch=main&style=for-the-badge&label=CI"
    $releaseBadge = "https://img.shields.io/github/v/release/$OrgName/$($Repo.Name)?style=for-the-badge&label=RELEASE"
    $licenseBadge = "https://img.shields.io/badge/license-GPL--3.0--or--later-315A9D?style=for-the-badge"
    $supportBadge = "https://img.shields.io/badge/Support-Lava.top-9C580C?style=for-the-badge"
    $downloadStandardBadge = "https://img.shields.io/badge/Download-Standard%20APK-$($Repo.AccentHex)?style=for-the-badge"
    $downloadOfflineBadge = "https://img.shields.io/badge/Download-Offline%20APK-0B7550?style=for-the-badge"
    $allReleasesBadge = "https://img.shields.io/badge/All-Releases-334155?style=for-the-badge"
    $editionsBadge = "https://img.shields.io/badge/Standard%20vs%20Offline-EDITIONS.md-475569?style=for-the-badge"
    $suiteBadge = "https://img.shields.io/badge/Full%20Suite-PharosSuite-1D1D1F?style=for-the-badge"

    $iconBlock = if ($IconPath) {
        "<p><img src=""$IconPath"" width=""96"" height=""96"" alt=""$($Repo.Name) icon""></p>`n"
    }
    else {
        ""
    }

    $ruGallery = New-GalleryMarkdown -Repo $Repo -Gallery $Gallery -Language "ru"
    $enGallery = New-GalleryMarkdown -Repo $Repo -Gallery $Gallery -Language "en"
    $ruGalleryBlock = if ($ruGallery) { "`n$ruGallery`n" } else { "" }
    $enGalleryBlock = if ($enGallery) { "`n$enGallery`n" } else { "" }

    $ruFeatures = ($Repo.FeaturesRu | ForEach-Object { "- $_" }) -join "`n"
    $enFeatures = ($Repo.FeaturesEn | ForEach-Object { "- $_" }) -join "`n"

    $navLinksRu = "<a href=""$releasesUrl""><strong>Релизы</strong></a> · <a href=""docs/EDITIONS.md""><strong>Редакции</strong></a> · <a href=""PRIVACY_POLICY.md""><strong>Конфиденциальность</strong></a> · <a href=""SECURITY_AUDIT.md""><strong>Аудит безопасности</strong></a> · <a href=""CHANGELOG.md""><strong>Журнал изменений</strong></a> · <a href=""CONTRIBUTING.md""><strong>Участие</strong></a> · <a href=""$OriginalRepoUrl""><strong>Pharos Suite</strong></a> · <a href=""$DonationUrl""><strong>Поддержать</strong></a>"
    $navLinksEn = "<a href=""$releasesUrl""><strong>Releases</strong></a> · <a href=""docs/EDITIONS.md""><strong>Editions</strong></a> · <a href=""PRIVACY_POLICY.md""><strong>Privacy</strong></a> · <a href=""SECURITY_AUDIT.md""><strong>Security Audit</strong></a> · <a href=""CHANGELOG.md""><strong>Changelog</strong></a> · <a href=""CONTRIBUTING.md""><strong>Contributing</strong></a> · <a href=""$OriginalRepoUrl""><strong>Pharos Suite</strong></a> · <a href=""$DonationUrl""><strong>Support</strong></a>"

    return @"
<div align="center">

$iconBlock# $($Repo.Name)

**$($Repo.TaglineEn)**

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русский-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
<a href="#english-version"><img src="https://img.shields.io/badge/English-1D1D1F?style=for-the-badge" alt="English version"></a>
<a href="$actionsUrl"><img src="$ciBadge" alt="CI"></a>
<a href="$releasesUrl"><img src="$releaseBadge" alt="Releases"></a>
<a href="LICENSE"><img src="$licenseBadge" alt="GPL-3.0-or-later"></a>
<a href="$DonationUrl"><img src="$supportBadge" alt="Support"></a>

<p>
<a href="$standardApkUrl"><img src="$downloadStandardBadge" alt="Download Standard APK"></a>
<a href="$offlineApkUrl"><img src="$downloadOfflineBadge" alt="Download Offline APK"></a>
<a href="$releasesUrl"><img src="$allReleasesBadge" alt="All Releases"></a>
<a href="docs/EDITIONS.md"><img src="$editionsBadge" alt="Standard vs Offline"></a>
<a href="$OriginalRepoUrl"><img src="$suiteBadge" alt="Full Suite Monorepo"></a>
</p>

<p>$navLinksEn</p>

</div>
$enGalleryBlock
---

<a id="русская-версия"></a>

## Русская версия

<p>$navLinksRu</p>

**$($Repo.Name)** (``$($Repo.PackageId)``) — $($Repo.TaglineRu).

$($Repo.SummaryRu)
$ruGalleryBlock
### Основные возможности

$ruFeatures

### Редакции Standard и Offline

Полное сравнение доступно в [docs/EDITIONS.md](docs/EDITIONS.md).

| Редакция | Разрешения манифеста | Назначение |
| --- | --- | --- |
| ``offline`` | Без ``INTERNET``, ``ACCESS_NETWORK_STATE``, ``USE_EXACT_ALARM``, ``MANAGE_EXTERNAL_STORAGE`` | Полностью локальная работа, изолированные устройства, F-Droid и IzzyOnDroid |
| ``standard`` | ``INTERNET`` и ``ACCESS_NETWORK_STATE`` только для добровольных функций; без ``USE_EXACT_ALARM`` и ``MANAGE_EXTERNAL_STORAGE`` | Добровольная E2EE-синхронизация (выключена по умолчанию) и проверка обновлений |

### E2EE-синхронизация и проверка обновлений (Zero-PII)

- Облачная E2EE-синхронизация в ``standard`` выключена по умолчанию: Google Drive (``appDataFolder``, OAuth 2.0 PKCE), Яндекс Диск (``app:/`` или WebDAV), Nextcloud/WebDAV (обязательный TLS). Локальный экспорт/импорт ``.phvault`` и Proton Drive через Android SAF bridge доступны в обеих редакциях.
- Проверка обновлений в ``standard`` обращается только к публичному GitHub Releases API (HTTPS ``GET``) без телеметрии, cookies и идентификаторов устройства. Интервал по умолчанию — **7 дней** (настраивается **7–30 дней**, ручная проверка или полное отключение). В ``offline`` сетевые запросы полностью отсутствуют.

> **Единый хаб и обновления (опционально):** установить и обновлять приложение можно вместе с остальным пакетом через **[PharosSuite]($OriginalRepoUrl)** ([скачать APK]($suiteApkUrl)) — **даже редакция ``offline`` (без разрешения ``INTERNET``) может обновляться через ``PharosSuite``** с проверкой SHA-256 и сертификата подписи. Прямая загрузка APK из этого репозитория по-прежнему полностью поддерживается.

### Сборка и тестирование

Требования: JDK 17+, Android SDK (``compileSdk 36``, ``targetSdk 36``, ``minSdk 26``), Gradle Wrapper.

``````bash
./gradlew :$($Repo.Module):testStandardDebugUnitTest :$($Repo.Module):testOfflineDebugUnitTest :$($Repo.Module):assembleOfflineRelease
``````

Дополнительные задачи:

``````bash
./gradlew :$($Repo.Module):assembleStandardRelease
./gradlew :$($Repo.Module):lintStandardDebug
``````

Параметры подписи передаются только через переменные окружения (``SIGNING_KEYSTORE_PATH``, ``SIGNING_STORE_PASSWORD``, ``SIGNING_KEY_ALIAS``, ``SIGNING_KEY_PASSWORD``). Ключи и пароли нельзя коммитить в репозиторий.

### Проверка контрольных сумм и подписи релиза

``````bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs <apk>
``````

Ожидаемый отпечаток SHA-256 публичного сертификата подписи релиза:

``````text
$SigningCertSha256
``````

### Непрерывная интеграция (CI)

Основной сборочный раннер — выделенный ``[self-hosted, windows, x64, oneplus8pro]`` с автоматическим резервированием на ``ubuntu-latest`` при недоступности. Проверки ``pull_request`` выполняются строго на ``ubuntu-latest``.

### Лицензия, атрибуция (GPL-3.0 §7(b)) и поддержка

Проект распространяется по лицензии **GPL-3.0-or-later с дополнительными условиями Section 7(b)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE).

- Оригинальный монорепозиторий: [$OriginalRepoUrl]($OriginalRepoUrl)
- Аккаунты организации (2): $OrgAccountsLine
- Разработчики (3): $DevelopersLine
- Форки, зеркала и производные работы должны сохранять уведомление об авторских правах, текст лицензии GPL-3.0-or-later, ссылку на оригинальный репозиторий и атрибуцию указанных аккаунтов и авторов.
- Добровольная поддержка (Lava.top): [$DonationUrl]($DonationUrl)

---

<a id="english-version"></a>

## English version

**$($Repo.Name)** (``$($Repo.PackageId)``) — $($Repo.TaglineEn).

$($Repo.SummaryEn)

### Key Features

$enFeatures

### Standard vs Offline Editions

See [docs/EDITIONS.md](docs/EDITIONS.md) for the full comparison.

| Edition | Manifest Permissions | Intended Use |
| --- | --- | --- |
| ``offline`` | No ``INTERNET``, ``ACCESS_NETWORK_STATE``, ``USE_EXACT_ALARM``, or ``MANAGE_EXTERNAL_STORAGE`` | Strictly local operation, air-gapped devices, F-Droid, and IzzyOnDroid |
| ``standard`` | ``INTERNET`` and ``ACCESS_NETWORK_STATE`` for opt-in features only; no ``USE_EXACT_ALARM`` or ``MANAGE_EXTERNAL_STORAGE`` | Opt-in E2EE sync (off by default) and release update checker |

### E2EE Sync and Zero-PII Update Checker

- Opt-in E2EE cloud sync in ``standard`` is off by default: Google Drive (``appDataFolder``, OAuth 2.0 PKCE), Yandex Disk (``app:/`` or WebDAV), and Nextcloud/WebDAV (TLS required). Local ``.phvault`` export/import and Proton Drive via the Android SAF bridge work in both editions.
- The ``standard`` update checker sends a minimal HTTPS ``GET`` to the public GitHub Releases API with zero telemetry, cookies, or device identifiers. Interval defaults to **7 days** (configurable **7–30 days**, manual check, or completely off). Completely absent in ``offline``.

> **Optional unified hub & verified updates:** you can install and update this app alongside the rest of the suite through **[PharosSuite]($OriginalRepoUrl)** ([download APK]($suiteApkUrl)) — **even the ``offline`` edition (zero ``INTERNET`` permission) can be updated through ``PharosSuite``** with SHA-256 and signing-certificate verification. Direct standalone downloads from this repository remain fully supported.

### Build and Test

Requirements: JDK 17+, Android SDK (``compileSdk 36``, ``targetSdk 36``, ``minSdk 26``), Gradle Wrapper.

``````bash
./gradlew :$($Repo.Module):testStandardDebugUnitTest :$($Repo.Module):testOfflineDebugUnitTest :$($Repo.Module):assembleOfflineRelease
``````

Additional tasks:

``````bash
./gradlew :$($Repo.Module):assembleStandardRelease
./gradlew :$($Repo.Module):lintStandardDebug
``````

Release signing credentials are supplied exclusively via environment variables (``SIGNING_KEYSTORE_PATH``, ``SIGNING_STORE_PASSWORD``, ``SIGNING_KEY_ALIAS``, ``SIGNING_KEY_PASSWORD``). Keystores and passwords must never be committed.

### Checksum and Signing Verification

``````bash
sha256sum -c SHA256SUMS.txt
apksigner verify --print-certs <apk>
``````

Expected public release signing certificate SHA-256 fingerprint:

``````text
$SigningCertSha256
``````

### Continuous Integration (CI)

Primary runner: dedicated ``[self-hosted, windows, x64, oneplus8pro]`` with automatic failover to ``ubuntu-latest`` when unavailable. All ``pull_request`` jobs run strictly on ``ubuntu-latest``.

### License, Attribution (GPL-3.0 §7(b)), and Support

This project is licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

- Original monorepo: [$OriginalRepoUrl]($OriginalRepoUrl)
- Organization accounts (2): $OrgAccountsLine
- Developers (3): $DevelopersLine
- Forks, mirrors, and derivative works must preserve the copyright notice, the GPL-3.0-or-later license text, the original repository URL, and attribution to the listed accounts and developers.
- Voluntary support (Lava.top): [$DonationUrl]($DonationUrl)
"@ + "`n"
}

function Test-NoTrackedSensitiveFiles {
    param([Parameter(Mandatory = $true)][string]$StageDir)
    $tracked = Invoke-Git -WorkingDir $StageDir -Arguments @("ls-files")
    if (-not $tracked.Output) {
        return
    }
    $lines = $tracked.Output -split "`r?`n"
    foreach ($line in $lines) {
        $trimmed = $line.Trim()
        if (-not $trimmed) {
            continue
        }
        if (Test-IsSensitiveRelativePath -RelativePath $trimmed) {
            throw "Refusing to commit sensitive file: $trimmed"
        }
    }
}

function Test-RemoteRepoExists {
    param([Parameter(Mandatory = $true)][string]$FullRepoName)
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $null = & gh repo view $FullRepoName --json name 2>&1
        return ($LASTEXITCODE -eq 0)
    }
    finally {
        $ErrorActionPreference = $prevPref
    }
}

function Sync-StandaloneRepo {
    param([Parameter(Mandatory = $true)][pscustomobject]$Repo)

    $stageDir = Join-Path $env:TEMP ("pharos-stage-" + $Repo.Name)
    $fullRepoName = "$OrgName/$($Repo.Name)"
    $remoteUrl = "https://github.com/$fullRepoName.git"
    $appSourceDir = Join-Path $RepoRoot $Repo.Module
    $hasModuleSource = Test-Path -LiteralPath $appSourceDir

    if (-not $Repo.IsScaffoldOnly -and -not $hasModuleSource) {
        throw "Expected module directory missing: $appSourceDir"
    }

    Write-Host ""
    Write-Host "=== $($Repo.Name) ($($Repo.Module) / $($Repo.PackageId)) ==="

    try {
        # Always clean before staging
        Remove-DirectorySafe -Path $stageDir
        New-Item -ItemType Directory -Path $stageDir -Force | Out-Null

        if ($hasModuleSource) {
            # Copy app module
            Write-Host "  [stage] Copying $($Repo.Module)/"
            Copy-FilteredDirectory -SourceDir $appSourceDir -DestinationDir (Join-Path $stageDir $Repo.Module)

            # Copy all 5 shared :core/* modules
            foreach ($coreMod in $SharedCoreModules) {
                $coreSrc = Join-Path $RepoRoot ("core\" + $coreMod)
                $coreDst = Join-Path $stageDir ("core\" + $coreMod)
                Write-Host "  [stage] Copying core/$coreMod/"
                Copy-FilteredDirectory -SourceDir $coreSrc -DestinationDir $coreDst
            }

            # Copy gradle wrapper directory
            Write-Host "  [stage] Copying gradle/"
            Copy-FilteredDirectory -SourceDir (Join-Path $RepoRoot "gradle") -DestinationDir (Join-Path $stageDir "gradle")

            # Copy root build and documentation files
            foreach ($rootFile in $RootFilesToCopy) {
                $srcFile = Join-Path $RepoRoot $rootFile
                $dstFile = Join-Path $stageDir $rootFile
                if (-not (Copy-OptionalFile -SourcePath $srcFile -DestinationPath $dstFile)) {
                    Write-Warning "  [stage] Optional root file not found: $rootFile"
                }
            }

            # Copy app-specific Fastlane metadata into standard standalone layout
            $fastlaneSrc = Join-Path $RepoRoot ("fastlane\metadata\" + $Repo.ShortName)
            if (Test-Path -LiteralPath $fastlaneSrc) {
                Write-Host "  [stage] Copying fastlane/metadata/$($Repo.ShortName)/ -> fastlane/metadata/android/"
                Copy-FilteredDirectory -SourceDir $fastlaneSrc -DestinationDir (Join-Path $stageDir "fastlane\metadata\android")
            }

            # Generate tailored settings.gradle
            Write-Utf8NoBom -Path (Join-Path $stageDir "settings.gradle") -Content (New-SettingsGradleContent -Repo $Repo)
            Write-Host "  [stage] Generated settings.gradle"
        }
        else {
            # Minimal fallback if a module directory is absent
            Write-Host "  [stage] Module $($Repo.Module)/ not found; copying minimal root files"
            foreach ($rootFile in $ScaffoldRootFiles) {
                $srcFile = Join-Path $RepoRoot $rootFile
                $dstFile = Join-Path $stageDir $rootFile
                if (-not (Copy-OptionalFile -SourcePath $srcFile -DestinationPath $dstFile)) {
                    Write-Warning "  [stage] Optional root file not found: $rootFile"
                }
            }
        }

        # Copy docs/EDITIONS.md into every staged standalone repo
        $editionsSrc = Join-Path $RepoRoot "docs\EDITIONS.md"
        if (Copy-OptionalFile -SourcePath $editionsSrc -DestinationPath (Join-Path $stageDir "docs\EDITIONS.md")) {
            Write-Host "  [stage] Copied docs/EDITIONS.md"
        }
        else {
            Write-Warning "  [stage] docs/EDITIONS.md not found at $editionsSrc"
        }

        # Copy optional .github/FUNDING.yml
        $fundingSrc = Join-Path $RepoRoot ".github\FUNDING.yml"
        if (Copy-OptionalFile -SourcePath $fundingSrc -DestinationPath (Join-Path $stageDir ".github\FUNDING.yml")) {
            Write-Host "  [stage] Copied .github/FUNDING.yml"
        }

        # Copy curated media (app icon + primary + optional extra screenshots)
        $media = Copy-CuratedMedia -Repo $Repo -StageDir $stageDir

        # Generate .github/workflows/android.yml
        Write-Utf8NoBom -Path (Join-Path $stageDir ".github\workflows\android.yml") -Content (New-WorkflowContent -Repo $Repo)
        Write-Host "  [stage] Generated .github/workflows/android.yml"

        # Generate bilingual README.md (RU + EN)
        Write-Utf8NoBom -Path (Join-Path $stageDir "README.md") -Content (New-ReadmeContent -Repo $Repo -Gallery $media.Gallery -IconPath $media.IconPath)
        Write-Host "  [stage] Generated README.md (RU + EN)"

        # Initialize clean standalone git repository on main branch
        $initRes = Invoke-Git -WorkingDir $stageDir -Arguments @("init", "-b", "main") -AllowFailure
        if ($initRes.ExitCode -ne 0) {
            [void](Invoke-Git -WorkingDir $stageDir -Arguments @("init"))
            [void](Invoke-Git -WorkingDir $stageDir -Arguments @("checkout", "-b", "main"))
        }

        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("config", "user.name", "Pharos Team"))
        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("config", "user.email", "team-ph4r0s@users.noreply.github.com"))
        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("add", "-A"))

        Test-NoTrackedSensitiveFiles -StageDir $stageDir

        $commitMsg = if ($hasModuleSource) {
            "chore: sync standalone $($Repo.Name) from PharosSuite"
        }
        else {
            "docs: bootstrap standalone $($Repo.Name) repository"
        }
        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("commit", "-m", $commitMsg))

        $fileCount = (Get-ChildItem -LiteralPath $stageDir -Recurse -File -Force |
            Where-Object { $_.FullName -notmatch "\\\.git\\" } |
            Measure-Object).Count
        Write-Host "  [git] Committed $fileCount files on branch main"

        if ($DryRun) {
            Write-Host "  [dry-run] Would ensure $fullRepoName exists (SkipCreate=$SkipCreate) and push main -> $remoteUrl"
            return
        }

        $exists = Test-RemoteRepoExists -FullRepoName $fullRepoName
        if (-not $exists) {
            if ($SkipCreate) {
                throw "Remote repository $fullRepoName does not exist and -SkipCreate was specified."
            }
            Write-Host "  [gh] Creating public repository $fullRepoName"
            $prevPref = $ErrorActionPreference
            $ErrorActionPreference = "Continue"
            try {
                $createOut = & gh repo create $fullRepoName --public --description $Repo.Description 2>&1
                $createExit = $LASTEXITCODE
            }
            finally {
                $ErrorActionPreference = $prevPref
            }
            if ($createExit -ne 0) {
                throw "gh repo create $fullRepoName failed (exit $createExit): $(($createOut | Out-String).Trim())"
            }
        }
        else {
            Write-Host "  [gh] Repository $fullRepoName already exists"
        }

        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("remote", "add", "origin", $remoteUrl))
        Write-Host "  [git] Pushing main to $remoteUrl (--force)"
        [void](Invoke-Git -WorkingDir $stageDir -Arguments @("push", "--force", "origin", "main"))
        Write-Host "  [done] Synced $fullRepoName"
    }
    finally {
        # Always reclaim C: disk space even when an error occurs
        if (Test-Path -LiteralPath $stageDir) {
            Remove-DirectorySafe -Path $stageDir
            Write-Host "  [cleanup] Removed staging directory $stageDir"
        }
    }
}

# Validate prerequisites
if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
    throw "Required tool 'git' was not found in PATH."
}
if (-not $DryRun -and -not (Get-Command gh -ErrorAction SilentlyContinue)) {
    throw "Required tool 'gh' was not found in PATH (required when not running with -DryRun)."
}

# Select target repositories
$targets = $Repositories
if ($RepoFilter) {
    $targets = @($Repositories | Where-Object { $_.Name -ieq $RepoFilter -or $_.ShortName -ieq $RepoFilter -or $_.Module -ieq $RepoFilter })
    if ($targets.Count -eq 0) {
        $validNames = ($Repositories | ForEach-Object { $_.Name }) -join ", "
        throw "No repository matched -RepoFilter '$RepoFilter'. Valid values: $validNames"
    }
}

Write-Host "Pharos Suite standalone sync"
Write-Host "  Source root    : $RepoRoot"
Write-Host "  ScreenshotsDir : $ScreenshotsDir"
Write-Host "  Target org     : $OrgName"
Write-Host "  Targets        : $(($targets | ForEach-Object { $_.Name }) -join ', ')"
Write-Host "  DryRun         : $DryRun"
Write-Host "  SkipCreate     : $SkipCreate"

foreach ($repo in $targets) {
    Sync-StandaloneRepo -Repo $repo
}

Write-Host ""
Write-Host "Completed standalone sync for $($targets.Count) repository(ies)."
