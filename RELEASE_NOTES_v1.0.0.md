# Pharos Suite v1.0.0

Release date: 2026-12-26 | `minSdk 26` · `targetSdk 36` · `compileSdk 36` | License: GPL-3.0-or-later (§7(b))

[Русская версия](#русская-версия) · [English version](#english-version)

---

<a id="русская-версия"></a>

## Русская версия

Первый стабильный релиз открытого Android-монорепозитория **Pharos Suite** (11 модулей: 6 независимых приложений и 5 общих библиотек ядра) от [Pharos Team](https://github.com/team-ph4r0s). Во всех модулях отсутствуют телеметрия, аналитика, реклама, crash-репортеры, Firebase и Google Play Services.

### Состав пакета (6 приложений)

| Приложение | Модуль / Package | Акцент | Основные возможности |
| --- | --- | --- | --- |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `COBALT` (`#1D5BD6`) | Адресная книга, поиск с RU/EN-транслитерацией, кластеризация дубликатов, очередь очистки, синхронизация дней рождения, UTF-8 vCard (до 4 МиБ), QR-обмен (до 400 Б), импорт с SIM, корзина и отмена, виджеты, vault (`PHAR02` / `ATEL01`) |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `EMERALD` (`#0B7550`) | T9-клавиатура (кириллица/латиница), журнал звонков, поддержка двух SIM, экран активного вызова, обработка `tel:`, фильтрация вызовов и чёрный список, трёхуровневая запись звонков (выключена по умолчанию) в зашифрованные `.phrec` (`PHAR02`) |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `TEAL` (`#0B7A8C`) | Повестка, месяц, временная сетка и годовая тепловая карта, кодек RFC 5545 (`.ics`, до 4 МиБ), повторы, быстрый ввод RU/EN, поиск свободных окон, напоминания (`SCHEDULE_EXACT_ALARM`), виджеты |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `AMBER` (`#9C580C`) | Поиск Room FTS4 (`UNICODE61`), Markdown-блоки/таблицы/шаблоны, вики-ссылки и граф, история ревизий, наброски, голосовые заметки, закрытые заметки (`PHAR02`), экспорт в Markdown, plain text, автономный HTML5 (строгий CSP, без JS), ZIP и A4 PDF |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `INDIGO` (`#3B4FD8`) | Будильники (повтор, нарастание громкости, задача на выключение, восстановление после перезагрузки), мировое время, таймеры, секундомер (`SCHEDULE_EXACT_ALARM`, без `FileProvider`) |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `SLATE` (`#334155`) | Многовкладочный локальный файловый менеджер, поиск/сортировка, ZIP/TAR с защитой от Zip-Slip и bomb-лимитами (`1 000` записей / `64 МиБ`), инспекция `.phvault`, контрольные суммы SHA-256 / SHA-512 |

### Общие библиотеки (5 модулей)

- `:core:design` — Material 3 (`Mineral Light`, `Deep Harbor Dark`, `AMOLED`, опциональный dynamic color), 6 акцентов, адаптивная навигация, тактильный отклик, экран атрибуции и поддержки (`PharosAboutSupportSheet`).
- `:core:common` — общие модели, нормализация, транслитерация, T9, поиск дубликатов, анализ качества контактов, SAF-утилиты, форматтеры, `SupportLinks`, debug-only `PharosStrictMode`.
- `:core:crypto` — потоковый шифрованный контейнер `PHAR02` (`PharosVaultStream`), чтение совместимых архивов `ATEL01` (`CryptoVaultEngine`), `KeystoreKeyManager`, `BiometricVaultHelper`, `VaultFileManager`.
- `:core:sync` — опциональный движок E2EE-синхронизации (`SyncEngine`, `PharosSyncWorker`, Room `SyncDatabase`), слияние HLC, `HostAllowlist`, `PharosHttpClient`, `NetworkAuditLogger`, OAuth 2.0 PKCE (`S256`) через Custom Tabs.
- `:core:interop` — единая маршрутизация deep links (`PharosDeepLinkParser` / `PharosInteropRouter`) и единый формат резервной копии пакета `PHSTE1` (`PharosSuiteBackupCodec`).

### Варианты сборки: `offline` и `standard`

| Вариант | Разрешения и поведение |
| --- | --- |
| `offline` | В базовых и итоговых манифестах отсутствуют `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM` и `MANAGE_EXTERNAL_STORAGE`. Полностью автономная работа, подходит для F-Droid и изолированных устройств. |
| `standard` | Добавляет `INTERNET` и `ACCESS_NETWORK_STATE` через `src/standard/AndroidManifest.xml` исключительно для добровольной E2EE-синхронизации (по умолчанию выключена). Все запросы проходят через `PharosHttpClient` и `HostAllowlist` и фиксируются в локальном `NetworkAuditLogger` (кольцевой буфер на `500` записей; без заголовков, cookie, токенов и тел запросов). |

Поддерживаемые провайдеры синхронизации (`standard`, удалённое хранилище видит только шифротекст):

- **Google Drive** (`appDataFolder`) — OAuth 2.0 PKCE (`drive.appdata`) без Google Play Services.
- **Яндекс Диск** (`app:/` и WebDAV) — OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) или пароль приложения WebDAV.
- **Nextcloud / WebDAV** — пользовательский URL, обязательный TLS (опционально HTTP только для `localhost`, `127.0.0.1` и RFC 1918 LAN).
- **Proton Drive** — локальный SAF Bridge (`.phvault` через системный Storage Access Framework, без прямых сетевых вызовов к серверам Proton).

### Ключевые технические улучшения v1.0.0

- **Шифрование `PHAR02`**: потоковый `AES-256-GCM` (256-битный ключ, 128-битный тег), заголовок 60 байт, PBKDF2-HMAC-SHA256 (`600 000` итераций по умолчанию, допустимый диапазон `100 000..2 000 000`), размер блока `65 536` байт, уникальный nonce и AAD на каждый блок, затирание паролей и буферов в памяти; сохранена совместимость чтения `ATEL01`.
- **Резервное копирование пакета `PHSTE1`**: бинарный формат с модулями, отсортированными по `appId`, проверкой `SHA-256` (`MessageDigest.isEqual`), строгим декодированием UTF-8 и лимитом полезной нагрузки `64 МиБ`; упаковывается внутрь контейнера `PHAR02` (пароль от `8` символов).
- **Deep links**: схемы `pharos://<app>/<path>` и `pharos-<app>://<path>` с валидацией длины (`512` символов URI, `256` символов параметра), отклонением управляющих символов, фрагментов, дублей query-ключей и path traversal.
- **Доступность и локализация**: соответствие контрастности WCAG 2.1 AA, масштабирование шрифта до `200%`, 100% паритет строк EN/RU (`1 664` пары строк в 7 файлах `strings.xml`, проверено скриптом `scripts/audit_i18n_and_manifests.ps1`).
- **Приватность и изоляция**: `android:allowBackup="false"`, явные `dataExtractionRules` и `fullBackupContent` во всех 6 приложениях, отсутствие захардкоженных секретов и `client_secret`, ключи подписи только через переменные окружения (`SIGNING_*`).

### Размеры R8 release APK (`offline`, без подписи)

Включены `minifyEnabled true` и `shrinkResources true` во всех 6 приложениях (`~1.95–2.44 MB` на APK):

| Модуль | Размер |
| --- | --- |
| `app-files` | 1.95 MB (2 047 770 байт) |
| `app-clock` | 2.13 MB (2 230 254 байт) |
| `app-notes` | 2.30 MB (2 406 622 байт) |
| `app-dialer` | 2.30 MB (2 413 562 байт) |
| `app-contacts` | 2.44 MB (2 557 562 байт) |
| `app-calendar` | 2.44 MB (2 558 054 байт) |

### Примечания

- Запись звонков в `PharosDialer` выключена по умолчанию и зависит от ограничений ОС/устройства; соблюдение законов о согласии на запись остаётся ответственностью пользователя.
- Подробности по архитектуре и безопасности: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md), [CHANGELOG.md](CHANGELOG.md).

### Лицензия, атрибуция (GPL-3.0-or-later §7(b)) и поддержка

Проект распространяется под лицензией **GPL-3.0-or-later** с дополнительными условиями **Section 7(b) (Appropriate Legal Notices)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE).

При распространении изменённых версий, форков и производных работ необходимо сохранять уведомления об авторских правах, текст GPL-3.0-or-later и следующие данные (в исходном коде, README и на экране «О приложении»):

- Исходный репозиторий: `https://github.com/team-ph4r0s/AtelierContacts`
- Участники Pharos Team: `@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`
- Поддержка проекта (строго добровольно для конечных пользователей): `https://app.lava.top/pharosteam`

---

<a id="english-version"></a>

## English version

Initial stable release of the open-source **Pharos Suite** Android monorepo (11 modules: 6 standalone apps and 5 shared core libraries) by [Pharos Team](https://github.com/team-ph4r0s). Every module ships with zero telemetry, zero analytics, zero ads, zero crash-reporting SDKs, no Firebase, and no Google Play Services.

### Applications (6 modules)

| App | Module / Package | Accent | Highlights |
| --- | --- | --- | --- |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `COBALT` (`#1D5BD6`) | Address book, RU/EN transliteration search, duplicate clustering, hygiene queue, birthday calendar sync, UTF-8 vCard (4 MiB cap), QR sharing (400 B cap), SIM import, trash and undo, widgets, encrypted vault (`PHAR02` / `ATEL01`) |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `EMERALD` (`#0B7550`) | Cyrillic/Latin T9 keypad, call log, dual-SIM routing, in-call UI, `tel:` handler, call screening and blocklist, opt-in 3-tier call recording (off by default) sealed as `.phrec` (`PHAR02`) |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `TEAL` (`#0B7A8C`) | Agenda, month, time grid, and year heatmap views, RFC 5545 (`.ics`, 4 MiB cap), recurrence engine, RU/EN natural-language quick entry, free-slot finder, reminders (`SCHEDULE_EXACT_ALARM`), widgets |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `AMBER` (`#9C580C`) | Room FTS4 (`UNICODE61`) search, Markdown blocks/tables/templates, wikilinks and graph view, revision history, sketch canvas, voice memos, locked notes (`PHAR02`), export to Markdown, plain text, self-contained HTML5 (strict CSP, zero JS), ZIP, and A4 PDF |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `INDIGO` (`#3B4FD8`) | Alarms (repeat schedule, crescendo, dismiss task, boot reschedule), world clock, timers, stopwatch (`SCHEDULE_EXACT_ALARM`, no `FileProvider`) |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `SLATE` (`#334155`) | Multi-tab local browser, search/sort, ZIP/TAR with Zip-Slip and bomb guards (`1,000` entries / `64 MiB` max), `.phvault` inspection, SHA-256 / SHA-512 checksums |

### Shared core libraries (5 modules)

- `:core:design` — Material 3 (`Mineral Light`, `Deep Harbor Dark`, `AMOLED`, optional dynamic color), 6 per-app accents, adaptive navigation, haptics, legal and support sheet (`PharosAboutSupportSheet`).
- `:core:common` — shared models, normalization, transliteration, T9, duplicate detection, contact health analyzer, SAF helpers, formatters, `SupportLinks`, debug-only `PharosStrictMode`.
- `:core:crypto` — `PHAR02` streaming vault (`PharosVaultStream`), legacy `ATEL01` read compatibility (`CryptoVaultEngine`), `KeystoreKeyManager`, `BiometricVaultHelper`, `VaultFileManager`.
- `:core:sync` — opt-in E2EE sync engine (`SyncEngine`, `PharosSyncWorker`, Room `SyncDatabase`), HLC merging, `HostAllowlist`, `PharosHttpClient`, `NetworkAuditLogger`, OAuth 2.0 PKCE (`S256`) via Custom Tabs.
- `:core:interop` — unified deep-link parser and router (`PharosDeepLinkParser` / `PharosInteropRouter`) and `PHSTE1` suite backup codec (`PharosSuiteBackupCodec`).

### Build flavors: `offline` vs `standard`

| Flavor | Permissions and behavior |
| --- | --- |
| `offline` | Zero `INTERNET`, zero `ACCESS_NETWORK_STATE`, zero `USE_EXACT_ALARM`, and zero `MANAGE_EXTERNAL_STORAGE`. Strictly local operation for F-Droid and air-gapped devices. |
| `standard` | Adds `INTERNET` and `ACCESS_NETWORK_STATE` via `src/standard/AndroidManifest.xml` solely for opt-in E2EE sync (disabled by default). All traffic goes through `PharosHttpClient` and `HostAllowlist` and is logged locally in `NetworkAuditLogger` (`500`-entry ring buffer; no headers, cookies, tokens, or payloads). |

Supported sync providers (`standard`; remote storage sees ciphertext only):

- **Google Drive** (`appDataFolder`) — OAuth 2.0 PKCE (`drive.appdata`) without Google Play Services.
- **Yandex Disk** (`app:/` and WebDAV) — OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) or WebDAV app password.
- **Nextcloud / WebDAV** — custom endpoint, TLS required (optional plaintext HTTP restricted to `localhost`, `127.0.0.1`, and RFC 1918 LAN).
- **Proton Drive** — local SAF Bridge (`.phvault` via Android Storage Access Framework; no direct network calls to Proton servers).

### Technical highlights

- **`PHAR02` encryption**: streaming `AES-256-GCM` (256-bit key, 128-bit tag), 60-byte header, PBKDF2-HMAC-SHA256 (`600,000` default iterations, validated range `100,000..2,000,000`), `65,536`-byte default chunks, per-chunk nonce and AAD, memory zeroing for passphrases and buffers; read compatibility for legacy `ATEL01` vaults.
- **`PHSTE1` suite backup codec**: binary container with modules sorted by `appId`, constant-time `SHA-256` digest verification (`MessageDigest.isEqual`), strict UTF-8 decoding, and `64 MiB` total payload cap; wrapped inside `PHAR02` (minimum `8`-character passphrase).
- **Deep links**: `pharos://<app>/<path>` and `pharos-<app>://<path>` with length bounds (`512` URI / `256` param), rejecting control characters, fragments, duplicate query keys, and path traversal.
- **Accessibility & localization**: WCAG 2.1 AA contrast compliance, `200%` font-scale hardening, and 100% EN/RU string parity (`1,664` string pairs across 7 `strings.xml` files, verified with `scripts/audit_i18n_and_manifests.ps1`).
- **Privacy & hardening**: `android:allowBackup="false"`, explicit `dataExtractionRules` and `fullBackupContent` across all 6 apps, zero hardcoded secrets or `client_secret` values, environment-only release signing (`SIGNING_*`).

### R8 release APK sizes (`offline`, unsigned)

`minifyEnabled true` and `shrinkResources true` enabled across all 6 apps (`~1.95–2.44 MB` per APK):

| Module | Size |
| --- | --- |
| `app-files` | 1.95 MB (2,047,770 bytes) |
| `app-clock` | 2.13 MB (2,230,254 bytes) |
| `app-notes` | 2.30 MB (2,406,622 bytes) |
| `app-dialer` | 2.30 MB (2,413,562 bytes) |
| `app-contacts` | 2.44 MB (2,557,562 bytes) |
| `app-calendar` | 2.44 MB (2,558,054 bytes) |

### Notes

- Call recording in `PharosDialer` is disabled by default and subject to OS and hardware limits; users are responsible for complying with applicable call-recording consent laws.
- Further documentation: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md), [CHANGELOG.md](CHANGELOG.md).

### License, attribution (GPL-3.0-or-later §7(b)) & support

Licensed under **GPL-3.0-or-later** with **Section 7(b) Additional Terms (Appropriate Legal Notices)** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

Modified versions, forks, and derivative works must preserve copyright notices, the GPL-3.0-or-later license text, and the following notices in source code, README, and each app's About screen:

- Original repository: `https://github.com/team-ph4r0s/AtelierContacts`
- Pharos Team handles: `@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`
- Support URL (strictly voluntary for end users): `https://app.lava.top/pharosteam`
