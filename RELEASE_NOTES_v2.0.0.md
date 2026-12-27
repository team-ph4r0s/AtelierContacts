# Pharos Suite v2.0.0

Release date: 2026-12-26 | `versionCode 2` · `versionName 2.0.0` | `minSdk 26` · `targetSdk 36` · `compileSdk 36` | License: GPL-3.0-or-later (§7(b))

[Русская версия](#русская-версия) · [English version](#english-version)

---

<a id="русская-версия"></a>

## Русская версия

Релиз **Pharos Suite v2.0.0** расширяет монорепозиторий [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) до **12 Gradle-модулей**: **7 независимых Android-приложений** и **5 общих библиотек ядра**. Собираются **14 подписанных релизных R8 APK** (7 `standard` + 7 `offline`). Во всех модулях нет телеметрии, аналитики, рекламы, crash-репортеров, Firebase и Google Play Services.

### Состав пакета (7 приложений, `versionCode 2`, `versionName 2.0.0`)

| Приложение | Модуль / Package | Акцент | Ключевые возможности и изменения v2.0.0 |
| --- | --- | --- | --- |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `#1D5BD6` | Локальная адресная книга, RU/EN-транслитерация, дубликаты, vCard/QR, синхронизация дней рождения, виджеты, vault (`PHAR02` / `ATEL01`), действие «Создать заметку» (`CreateNote`) в `PharosNotes` |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `#0B7550` | T9 (кириллица/латиница), журнал звонков, две SIM, экран вызова, фильтрация и чёрный список, opt-in запись звонков в `.phrec` (`PHAR02`, выключена по умолчанию), действие `CreateNote` в `PharosNotes` |
| **PharosMessages** | `:app-messages` (`team.pharos.messages`) | `#2563EB` | **Новое приложение:** клиент SMS/MMS по умолчанию, локальный спам-фильтр и карантин, извлечение OTP (RU/EN), офлайн-проверка ссылок без DNS/сети, подсчёт сегментов GSM-7/UCS-2, скрытие содержимого на экране блокировки, действие `CreateNote` в `PharosNotes` |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `#0B7A8C` | Повестка, месяц, сетка, годовая тепловая карта, `.ics` (RFC 5545), повторы, быстрый ввод RU/EN, поиск свободных окон, напоминания (`SCHEDULE_EXACT_ALARM`), действие `CreateNote` в `PharosNotes` |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `#9C580C` | FTS4-поиск, Markdown, шаблоны, ревизии, голосовые заметки, наброски, закрытые заметки (`PHAR02`), **цветные связи графа** (Авто, по тегу, по блокноту, направление; 7 пресетов и пользовательские подписи рёбер), приём `CreateNote` из Contacts/Dialer/Messages/Calendar |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `#3B4FD8` | Будильники (повтор, нарастание громкости, задача на выключение, восстановление после перезагрузки), мировое время, таймеры, секундомер |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `#334155` | Многовкладочный файловый менеджер, ZIP/TAR/`.phvault` с усиленными проверками `ArchiveEngine`, SHA-256/SHA-512; в **`standard`** добавлены **SFTP, FTPS, FTP, WebDAV и SMB**, менеджер SSH-ключей и проверка хоста **TOFU** |

### Основные технические изменения

- **Плавность 120 Гц и отзывчивость:** переходы `PharosTabContainer` и `PharosOverlayHost` в `:core:design`; фильтрация списков, расчёт графа заметок и листинг каталогов вынесены из главного потока.
- **Проверка обновлений без PII (`standard`):** `GitHubReleaseUpdateChecker` выполняет только HTTPS `GET` к API релизов GitHub без редиректов и идентификаторов устройства; интервал `7` дней по умолчанию (настраивается до `30` дней), ручной режим или полное отключение. В `offline` полностью исключена.
- **Усиление шифрования и синхронизации:** атомарная запись после шифрования для `PHAR02` (`ATEL01` мин. размер 71 байт), строгие границы `PHSTE1` (`64 МиБ`, `MessageDigest.isEqual`, строгий UTF-8), защита `HybridLogicalClock` от сдвига в будущее > 24 часов, затирание буферов токенов OAuth, fail-closed TLS для FTPS, защита от XXE в WebDAV, проверки symlink/hardlink и канонического пути в `ArchiveEngine` (`1 000` записей / `64 МиБ`).
- **Двусторонняя связка 7 приложений (`:core:interop`):** единые `<queries>` в манифесте `:core:interop` и прямые переходы между всеми приложениями (создание события, контакта, SMS, заметки, переход в звонилку, будильники/таймеры и нужную папку `PharosFiles`, включая открытие `.md`/`.txt`/`.vcf`/`.ics`/`.phvault`).
- **Предупреждения о согласии на запись:** в `PharosDialer` постоянная карточка и диалог согласия (`StGB §201`, `GDPR`, всестороннее согласие США, «на ваш страх и риск») блокируют включение автозаписи и ручную запись без подтверждения; в `PharosNotes` добавлено спокойное напоминание в листе голосовой заметки.
- **Типографика без обрезки `...`:** в `:core:design` и во всех 7 приложениях расширены многострочные заголовки/подписи и исправлен нижний отступ `NewMessageScreen` под 3-кнопочную панель навигации Android 15.

### Сборки `standard` и `offline`

Оба варианта используют единый локальный код ядра; полное сравнение разрешений, зависимостей и протоколов приведено в [docs/EDITIONS.md](docs/EDITIONS.md).

- **`offline`** — в манифесте нет `INTERNET` и `ACCESS_NETWORK_STATE`; клиенты SFTP/FTPS/FTP/WebDAV/SMB (`jsch`, `smbj`, `bcprov`), E2EE-синхронизация и проверка обновлений исключены на уровне сборки. Рекомендуется для F-Droid, IzzyOnDroid и изолированных устройств.
- **`standard`** — добавляет сетевые разрешения только для добровольных функций (выключены по умолчанию): E2EE-синхронизация, удалённые протоколы `PharosFiles` и проверка обновлений GitHub Releases.

### Размеры APK и проверка подлинности

Измеренные размеры всех 14 подписанных R8 release APK (`versionCode 2`, `versionName 2.0.0`, `dependenciesInfo` отключён, `offline` без `INTERNET` / `ACCESS_NETWORK_STATE` / сетевых библиотек `jsch`/`smbj`/`bcprov`). Суммарный размер: **`offline` — `16.56 MB`**, **`standard` — `18.35 MB`**. Полные хеши SHA-256 — в файле `SHA256SUMS.txt`, прикреплённом к релизу.

| Приложение | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosContacts** (`app-contacts-*-release.apk`) | `2.57 MB` | `2.57 MB` |
| **PharosDialer** (`app-dialer-*-release.apk`) | `2.47 MB` | `2.45 MB` |
| **PharosMessages** (`app-messages-*-release.apk`) | `2.08 MB` | `2.08 MB` |
| **PharosCalendar** (`app-calendar-*-release.apk`) | `2.58 MB` | `2.57 MB` |
| **PharosNotes** (`app-notes-*-release.apk`) | `2.53 MB` | `2.53 MB` |
| **PharosClock** (`app-clock-*-release.apk`) | `2.30 MB` | `2.29 MB` |
| **PharosFiles** (`app-files-*-release.apk`) | `3.81 MB` | `2.07 MB` |

1. Проверить контрольные суммы:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Проверить подпись APK (`apksigner` из Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Ожидаемый отпечаток SHA-256 сертификата подписи релиза:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

### Примечания и документация

- Подробности: [CHANGELOG.md](CHANGELOG.md), [docs/EDITIONS.md](docs/EDITIONS.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).
- Запись звонков в `PharosDialer` выключена по умолчанию; соблюдение законодательства о согласии на запись остаётся ответственностью пользователя.

### Лицензия, атрибуция (GPL-3.0-or-later §7(b)) и поддержка

Распространяется под **GPL-3.0-or-later** с дополнительными условиями **Section 7(b)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE). Форки и производные работы обязаны сохранять уведомления об авторских правах и следующую атрибуцию:

- Репозиторий: `https://github.com/team-ph4r0s/PharosSuite`
- Разработчики: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (аккаунты организации: `@team-ph4r0s`, `@ph4r0s-team`)
- Добровольная поддержка проекта: `https://app.lava.top/pharosteam`

---

<a id="english-version"></a>

## English version

**Pharos Suite v2.0.0** expands the [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) monorepo to **12 Gradle modules**: **7 standalone Android applications** and **5 shared core libraries**, shipping **14 signed R8 release APKs** (7 `standard` + 7 `offline`). Every module ships with zero telemetry, zero analytics, zero ads, zero crash reporting SDKs, no Firebase, and no Google Play Services.

### Applications (7 apps, `versionCode 2`, `versionName 2.0.0`)

| App | Module / Package | Accent | Highlights & v2.0.0 changes |
| --- | --- | --- | --- |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `#1D5BD6` | Local address book, RU/EN transliteration, duplicate clustering, vCard/QR, birthday sync, widgets, encrypted vault (`PHAR02` / `ATEL01`), `CreateNote` action into `PharosNotes` |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `#0B7550` | Cyrillic/Latin T9 keypad, call log, dual-SIM, in-call UI, call screening and blocklist, opt-in `.phrec` (`PHAR02`) call recording (off by default), `CreateNote` action into `PharosNotes` |
| **PharosMessages** | `:app-messages` (`team.pharos.messages`) | `#2563EB` | **New app:** default SMS/MMS client, on-device spam filter and quarantine, RU/EN OTP extraction, offline link safety inspection (zero DNS/network requests), GSM-7/UCS-2 segment counter, redacted lock-screen previews, `CreateNote` action into `PharosNotes` |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `#0B7A8C` | Agenda, month, time grid, year heatmap, `.ics` (RFC 5545), recurrence, RU/EN quick entry, free-slot finder, reminders (`SCHEDULE_EXACT_ALARM`), `CreateNote` action into `PharosNotes` |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `#9C580C` | FTS4 search, Markdown, templates, revisions, voice memos, sketch canvas, locked notes (`PHAR02`), **colored graph links** (Auto, by tag, by notebook, direction; 7 presets and custom edge labels), `CreateNote` receiver from Contacts/Dialer/Messages/Calendar |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `#3B4FD8` | Alarms (repeat, crescendo, dismiss task, boot reschedule), world clock, timers, stopwatch |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `#334155` | Multi-tab file browser, hardened ZIP/TAR/`.phvault` via `ArchiveEngine`, SHA-256/SHA-512; **`standard`** adds **SFTP, FTPS, FTP, WebDAV, and SMB**, SSH key management, and **TOFU** host verification |

### Key technical changes

- **120Hz motion & responsiveness:** `PharosTabContainer` and `PharosOverlayHost` transitions in `:core:design`; filtering, graph computation, and directory listings moved off the main thread.
- **Zero-PII update checker (`standard`):** `GitHubReleaseUpdateChecker` makes unauthenticated HTTPS `GET` requests to the GitHub Releases API with redirects disabled and no device or account IDs; defaults to every 7 days, configurable up to 30 days, manual, or off. Omitted from `offline` builds.
- **Backup & sync hardening:** atomic write-after-encrypt for `PHAR02` (`ATEL01` 71-byte minimum container bound), strict `PHSTE1` limits (`64 MiB`, `MessageDigest.isEqual`, strict UTF-8), 24-hour future skew guard in `HybridLogicalClock`, OAuth token response buffer wiping, fail-closed FTPS TLS verification, WebDAV XXE hardening, and `ArchiveEngine` symlink/hardlink and canonical containment guards (`1,000` entries / `64 MiB`).
- **Bidirectional 7-app linking (`:core:interop`):** unified `<queries>` manifest declarations in `:core:interop` and direct cross-app actions across all seven apps (create event, open/create contact, compose SMS, create note, dial number, jump to Clock tabs, and open paths or `.md`/`.txt`/`.vcf`/`.ics`/`.phvault` items in `PharosFiles`).
- **Call & voice recording consent warnings:** `PharosDialer` gates auto-record and manual recording behind a persistent warning card and explicit consent dialog (`StGB §201`, `GDPR`, US all-party consent states, at your own risk); `PharosNotes` displays a calm consent reminder inside the voice memo sheet.
- **Typography & inset polish:** multi-line title/subtitle wrapping across `:core:design` and all 7 apps to eliminate truncated `...` labels, plus a fix for `NewMessageScreen` bottom insets over the Android 15 3-button navigation bar.

### Standard vs Offline editions

Both editions share the same local core codebase; see [docs/EDITIONS.md](docs/EDITIONS.md) for the full permissions, dependency, and protocol breakdown.

- **`offline`** — zero `INTERNET` and `ACCESS_NETWORK_STATE` permissions; SFTP/FTPS/FTP/WebDAV/SMB libraries (`jsch`, `smbj`, `bcprov`), E2EE sync, and the update checker are excluded at build time. Recommended for F-Droid, IzzyOnDroid, and air-gapped devices.
- **`standard`** — adds network permissions solely for opt-in features (disabled by default): E2EE sync, `PharosFiles` remote protocols, and GitHub Releases update checks.

### APK sizes & verification

Measured sizes for all 14 signed R8 release APKs (`versionCode 2`, `versionName 2.0.0`, `dependenciesInfo` absent, `offline` verified free of `INTERNET` / `ACCESS_NETWORK_STATE` / `jsch`/`smbj`/`bcprov`). Suite totals: **`offline` — `16.56 MB`**, **`standard` — `18.35 MB`**. Full SHA-256 digests are in the attached `SHA256SUMS.txt`.

| App | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosContacts** (`app-contacts-*-release.apk`) | `2.57 MB` | `2.57 MB` |
| **PharosDialer** (`app-dialer-*-release.apk`) | `2.47 MB` | `2.45 MB` |
| **PharosMessages** (`app-messages-*-release.apk`) | `2.08 MB` | `2.08 MB` |
| **PharosCalendar** (`app-calendar-*-release.apk`) | `2.58 MB` | `2.57 MB` |
| **PharosNotes** (`app-notes-*-release.apk`) | `2.53 MB` | `2.53 MB` |
| **PharosClock** (`app-clock-*-release.apk`) | `2.30 MB` | `2.29 MB` |
| **PharosFiles** (`app-files-*-release.apk`) | `3.81 MB` | `2.07 MB` |

1. Verify checksums:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Verify APK signature (`apksigner` from Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Expected release signing certificate SHA-256 fingerprint:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

### Notes & documentation

- Further reading: [CHANGELOG.md](CHANGELOG.md), [docs/EDITIONS.md](docs/EDITIONS.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).
- Call recording in `PharosDialer` is off by default; complying with applicable call-recording consent laws remains the user's responsibility.

### License, attribution (GPL-3.0-or-later §7(b)) & support

Licensed under **GPL-3.0-or-later** with **Section 7(b) Additional Terms** — see [LICENSE](LICENSE) and [NOTICE](NOTICE). Forks and derivative works must preserve copyright notices and the following attribution:

- Repository: `https://github.com/team-ph4r0s/PharosSuite`
- Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (org accounts: `@team-ph4r0s`, `@ph4r0s-team`)
- Voluntary support: `https://app.lava.top/pharosteam`
