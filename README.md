<div align="center">

# PharosContacts & Pharos Suite

**Open-source Android workspace: offline-first core, zero telemetry, opt-in E2EE sync**

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русский-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
<a href="#english-version"><img src="https://img.shields.io/badge/English-1D1D1F?style=for-the-badge" alt="English version"></a>
<a href="https://github.com/team-ph4r0s/AtelierContacts/actions"><img src="https://img.shields.io/github/actions/workflow/status/team-ph4r0s/AtelierContacts/android.yml?branch=main&style=for-the-badge&label=CI" alt="CI"></a>
<a href="https://github.com/team-ph4r0s/AtelierContacts/releases"><img src="https://img.shields.io/github/v/release/team-ph4r0s/AtelierContacts?style=for-the-badge&label=Releases" alt="Releases"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-315A9D?style=for-the-badge" alt="GPL-3.0-or-later"></a>

<p>
  <a href="https://github.com/team-ph4r0s/AtelierContacts/releases"><strong>Releases</strong></a>
  · <a href="docs/ARCHITECTURE.md"><strong>Architecture</strong></a>
  · <a href="docs/OAUTH_SETUP.md"><strong>OAuth Setup</strong></a>
  · <a href="SECURITY_AUDIT.md"><strong>Security Audit</strong></a>
  · <a href="PRIVACY_POLICY.md"><strong>Privacy</strong></a>
  · <a href="CONTRIBUTING.md"><strong>Contributing</strong></a>
  · <a href="CHANGELOG.md"><strong>Changelog</strong></a>
  · <a href="https://app.lava.top/pharosteam"><strong>Support</strong></a>
</p>

</div>

---

## Pharos Suite

| Icon | Module | Accent | Purpose |
| --- | --- | --- | --- |
| <img src="docs/assets/icons/contacts.png" width="36" alt="PharosContacts"> | **PharosContacts** (`:app-contacts`) | `COBALT` (`#1D5BD6`) | Address book cleanup, duplicate clustering, birthdays sync, vCard, QR sharing, SIM import, encrypted vault |
| <img src="docs/assets/icons/dialer.png" width="36" alt="PharosDialer"> | **PharosDialer** (`:app-dialer`) | `EMERALD` (`#0B7550`) | Cyrillic/Latin T9 keypad, call history, call screening & blocklist, in-call UI, 3-tier call recording |
| <img src="docs/assets/icons/calendar.png" width="36" alt="PharosCalendar"> | **PharosCalendar** (`:app-calendar`) | `TEAL` (`#0B7A8C`) | Agenda, month, time grid & year heatmap, RFC 5545 (`.ics`), RU/EN natural-language entry, widgets |
| <img src="docs/assets/icons/notes.png" width="36" alt="PharosNotes"> | **PharosNotes** (`:app-notes`) | `AMBER` (`#9C580C`) | FTS4 search, Markdown tables & templates, wikilinks graph, locked notes, sketches, voice memos, export |
| <img src="docs/assets/icons/clock.png" width="36" alt="PharosClock"> | **PharosClock** (`:app-clock`) | `INDIGO` (`#3B4FD8`) | Alarms with dismiss tasks & boot reschedule, world clock, timers, stopwatch |
| <img src="docs/assets/icons/files.png" width="36" alt="PharosFiles"> | **PharosFiles** (`:app-files`) | `SLATE` (`#334155`) | Multi-tab local browser, ZIP/TAR archives, `.phvault` inspection, SHA-256 / SHA-512 checksums |

## Screenshots

Captured directly on OnePlus 8 Pro (Android, 100% display scale, light and dark themes).

| PharosContacts | PharosDialer | PharosCalendar |
| :---: | :---: | :---: |
| <img src="docs/screenshots/contacts-light.png" width="220" alt="PharosContacts main screen (light)"> | <img src="docs/screenshots/dialer-keypad.png" width="220" alt="PharosDialer T9 keypad (light)"> | <img src="docs/screenshots/calendar-month.png" width="220" alt="PharosCalendar month view (light)"> |
| Contacts tab, light (`COBALT`) | T9 keypad (RU/EN), light (`EMERALD`) | Month view, light (`TEAL`) |

| PharosNotes | PharosClock | PharosFiles |
| :---: | :---: | :---: |
| <img src="docs/screenshots/notes-dark.png" width="220" alt="PharosNotes main screen (dark)"> | <img src="docs/screenshots/clock-alarms.png" width="220" alt="PharosClock alarms (light)"> | <img src="docs/screenshots/files-browse.png" width="220" alt="PharosFiles browser (light)"> |
| Notes list & filters, dark (`AMBER`) | Alarms & world clock, light (`INDIGO`) | Local file browser, light (`SLATE`) |

---

<a id="русская-версия"></a>

## Русская версия

**PharosContacts** — основное приложение открытого пакета **Pharos Suite** от [Pharos Team](https://github.com/team-ph4r0s). Шесть модулей используют общие библиотеки `:core:design`, `:core:common`, `:core:crypto`, `:core:sync` и `:core:interop`. В приложениях нет телеметрии, рекламы, аналитики, crash-репортеров, Firebase и Google Play Services.

### Варианты сборки (flavors)

| Вариант | Разрешения в манифесте | Назначение |
| --- | --- | --- |
| `offline` | `INTERNET` отсутствует, `ACCESS_NETWORK_STATE` отсутствует, `USE_EXACT_ALARM` отсутствует | Полностью локальная работа, F-Droid, изолированные устройства |
| `standard` | `INTERNET` и `ACCESS_NETWORK_STATE` только для добровольной синхронизации | Сквозная зашифрованная (E2EE) синхронизация с выбранным провайдером и локальный Network Audit Log (по умолчанию выключена) |

### Сквозная шифрованная синхронизация (E2EE)

Полезная нагрузка шифруется на устройстве до передачи (контейнер `PHAR02`, потоковый `AES-256-GCM`, чтение совместимых архивов `ATEL01`). Удалённое хранилище видит только шифротекст.

| Провайдер | Режим | Особенности |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE без Google Play Services |
| Яндекс Диск | `app:/` и WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) или пароль приложения WebDAV |
| Nextcloud / WebDAV | Пользовательский URL | Self-hosted сервер, обязательный TLS, настраиваемая папка |
| Proton Drive | SAF Bridge | Экспорт и импорт `.phvault` через системный Storage Access Framework |

### Возможности приложений

- **PharosContacts** (`:app-contacts`): поиск по имени, телефону, заметкам и тегам с RU/EN-транслитерацией; кластеризация дубликатов; очередь очистки данных; идемпотентная синхронизация дней рождения с календарём; импорт и экспорт UTF-8 vCard; QR-обмен контактами; импорт с SIM; корзина и отмена действий; виджеты избранного и быстрого контакта; шифрованный vault (`PHAR02` / `ATEL01`).
- **PharosDialer** (`:app-dialer`): клавиатура с T9 (кириллица и латиница); быстрый набор; журнал звонков; режим звонилки по умолчанию и фильтрация вызовов (`PharosCallScreeningService`); чёрный список; экран активного вызова; зашифрованное хранилище записей; экран диагностики; трёхуровневая запись звонков:
  1. Уровень 1 — стандартные аудиоисточники Android (`VOICE_CALL`, `VOICE_COMMUNICATION`, `MIC`) в зависимости от возможностей ОС и устройства.
  2. Уровень 2 — системный / OEM / root-путь (при наличии поддержки и явном включении пользователем).
  3. Уровень 3 — громкая связь / ручной импорт через SAF при аппаратных ограничениях.
  Запись выключена по умолчанию; пользователь обязан соблюдать применимое законодательство о согласии на запись разговоров.
- **PharosCalendar** (`:app-calendar`): представления «Повестка», «Месяц», временная сетка и годовая тепловая карта; кодек RFC 5545 (`.ics`); движок повторяющихся событий; быстрый ввод на естественном языке (RU/EN); поиск свободных окон; напоминания; виджеты повестки и компактного месяца.
- **PharosNotes** (`:app-notes`): полнотекстовый поиск Room FTS4 (`UNICODE61`); Markdown-блоки, таблицы и шаблоны; вики-ссылки с обратными ссылками и графом; история ревизий; наброски (canvas), голосовые заметки и вложения; шифрование закрытых заметок; экспорт в Markdown (YAML frontmatter), plain text, автономный HTML5 (без JS и внешних ресурсов), ZIP и A4 PDF.
- **PharosClock** (`:app-clock`): будильники (повтор по дням, нарастание громкости, задача на выключение, восстановление после перезагрузки); мировое время; таймеры; секундомер.
- **PharosFiles** (`:app-files`): многовкладочный локальный браузер файлов; поиск и сортировка; работа с архивами ZIP и TAR (с защитой путей); инспекция контейнеров `.phvault`; вычисление контрольных сумм SHA-256 и SHA-512.
- **Межмодульная интеграция** (`:core:interop`): deep links между приложениями пакета (`PharosDeepLink` / `PharosInteropRouter`) и единый формат резервной копии пакета `PHSTE1`, упаковываемый в зашифрованный контейнер `PHAR02`.

### Сборка и размеры R8 release APK

Требования: JDK 17+, Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`), Gradle Wrapper.

```bash
./gradlew assembleOfflineRelease
./gradlew assembleStandardRelease
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Фактический размер R8-сборок `offline` release APK (до подписи): `~1.95–2.44 MB` на приложение.

| Модуль | Размер (`offline` release, R8) |
| --- | --- |
| `app-files` | 1.95 MB (2 047 770 байт) |
| `app-clock` | 2.13 MB (2 230 254 байт) |
| `app-notes` | 2.30 MB (2 406 622 байт) |
| `app-dialer` | 2.30 MB (2 413 562 байт) |
| `app-contacts` | 2.44 MB (2 557 562 байт) |
| `app-calendar` | 2.44 MB (2 558 054 байт) |

Параметры подписи передаются только через переменные окружения (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Ключи и пароли нельзя коммитить. Настройка OAuth Client ID описана в [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Лицензия, обязательная атрибуция (GPL-3.0 §7(b)) и поддержка

Проект распространяется по лицензии **GPL-3.0-or-later с дополнительными условиями Section 7(b) (Appropriate Legal Notices)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE).

Любой, кто распространяет изменённые версии, форки или производные работы, обязан сохранять:
- уведомления об авторских правах и текст лицензии GPL-3.0-or-later;
- ссылку на исходный репозиторий: `https://github.com/team-ph4r0s/AtelierContacts`;
- упоминание всех 5 участников Pharos Team: `@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`;
- ссылку поддержки проекта: `https://app.lava.top/pharosteam` (для конечных пользователей поддержка строго добровольна; см. [NOTICE](NOTICE)).

Эти уведомления должны сохраняться в исходном коде, в README и на экране «О приложении» (Appropriate Legal Notices).

<a href="#english-version"><img src="https://img.shields.io/badge/English%20version-1D1D1F?style=for-the-badge" alt="English version"></a>

---

<a id="english-version"></a>

## English version

**PharosContacts** is the flagship module of the open-source **Pharos Suite** by [Pharos Team](https://github.com/team-ph4r0s). Six focused Android apps share `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, and `:core:interop`. Every module ships with zero telemetry, zero ads, zero analytics, zero crash-reporting SDKs, no Firebase, and no Google Play Services.

### Distribution flavors

| Flavor | Manifest permissions | Purpose |
| --- | --- | --- |
| `offline` | No `INTERNET`, no `ACCESS_NETWORK_STATE`, no `USE_EXACT_ALARM` | Strictly local operation, F-Droid, air-gapped devices |
| `standard` | `INTERNET` and `ACCESS_NETWORK_STATE` for opt-in sync only | End-to-end encrypted (E2EE) sync to a user-selected provider plus a local Network Audit Log (disabled by default) |

### End-to-end encrypted sync

Payloads are encrypted on-device before upload using the streaming `PHAR02` (`AES-256-GCM`) envelope, with read compatibility for legacy `ATEL01` vaults. Remote providers store ciphertext only.

| Provider | Mode | Notes |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE without Google Play Services |
| Yandex Disk | `app:/` and WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) or WebDAV app password |
| Nextcloud / WebDAV | Custom endpoint | Self-hosted server, TLS required, configurable remote folder |
| Proton Drive | SAF Bridge | Export/import `.phvault` containers through Android Storage Access Framework |

### Shipped application highlights

- **PharosContacts** (`:app-contacts`): search across names, phone numbers, notes, and tags with RU/EN transliteration; duplicate clustering; data hygiene queue; idempotent birthday calendar sync; UTF-8 vCard import/export; QR contact sharing; SIM import; trash and undo; favorites and quick-contact widgets; encrypted vault backup (`PHAR02` / `ATEL01`).
- **PharosDialer** (`:app-dialer`): Cyrillic/Latin T9 keypad; speed dial; call history; default dialer support and call screening (`PharosCallScreeningService`); blocklist; in-call UI; encrypted recording store; recording diagnostics screen; 3-tier call recording:
  1. Tier 1 — standard Android audio sources (`VOICE_CALL`, `VOICE_COMMUNICATION`, `MIC`) depending on OS and device support.
  2. Tier 2 — OEM / system / root path detection when supported and explicitly enabled by the user.
  3. Tier 3 — speakerphone / manual SAF import fallback where Android restricts direct call audio capture.
  Call recording is off by default; users are responsible for complying with local call-recording consent laws.
- **PharosCalendar** (`:app-calendar`): agenda, month, time grid, and year heatmap views; RFC 5545 (`.ics`) codec; recurrence engine; RU/EN natural-language quick entry; free-slot finder; reminders; agenda and compact month widgets.
- **PharosNotes** (`:app-notes`): Room FTS4 (`UNICODE61`) full-text search; Markdown blocks, tables, and templates; wikilinks with backlinks and graph view; revision history; sketch canvas, voice memos, and attachments; encrypted locked notes; export to Markdown (YAML frontmatter), plain text, self-contained HTML5 (zero JS, zero external resources), ZIP, and A4 PDF.
- **PharosClock** (`:app-clock`): alarms (repeat schedule, crescendo, dismiss task, boot reschedule); world clock; timers; stopwatch.
- **PharosFiles** (`:app-files`): multi-tab local browser; search and sort; ZIP and TAR archive engine with path-traversal protection; `.phvault` archive inspection; SHA-256 and SHA-512 checksum verification.
- **Cross-app interop** (`:core:interop`): suite deep links (`PharosDeepLink` / `PharosInteropRouter`) and unified `PHSTE1` suite backup wrapped inside a `PHAR02` encrypted vault.

### Build & R8 release APK sizes

Requirements: JDK 17+, Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`), Gradle Wrapper.

```bash
./gradlew assembleOfflineRelease
./gradlew assembleStandardRelease
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Measured R8 `offline` release APK sizes (unsigned): `~1.95–2.44 MB` per app.

| Module | Size (`offline` release, R8) |
| --- | --- |
| `app-files` | 1.95 MB (2,047,770 bytes) |
| `app-clock` | 2.13 MB (2,230,254 bytes) |
| `app-notes` | 2.30 MB (2,406,622 bytes) |
| `app-dialer` | 2.30 MB (2,413,562 bytes) |
| `app-contacts` | 2.44 MB (2,557,562 bytes) |
| `app-calendar` | 2.44 MB (2,558,054 bytes) |

Release signing uses environment variables only (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Never commit keystores, private keys, or passwords. Public OAuth Client ID setup is documented in [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — monorepo module layout (`:core:*` and `:app-*`).
- [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md) — OAuth 2.0 PKCE setup for Google Drive and Yandex Disk.
- [SECURITY_AUDIT.md](SECURITY_AUDIT.md) — vault envelope, AAD, backup exclusions, and threat boundaries.
- [PRIVACY_POLICY.md](PRIVACY_POLICY.md) — `offline` vs `standard` permissions and data handling.
- [CONTRIBUTING.md](CONTRIBUTING.md) — contribution workflow and coding conventions.
- [CHANGELOG.md](CHANGELOG.md) — release history.

### License, attribution (GPL-3.0 §7(b)) & support

Licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms (Appropriate Legal Notices)** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

Anyone distributing modified versions, forks, or derivative works must retain:
- copyright notices and the GPL-3.0-or-later license text;
- the original repository URL: `https://github.com/team-ph4r0s/AtelierContacts`;
- attribution to all 5 Pharos Team handles: `@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`;
- the support link: `https://app.lava.top/pharosteam` (strictly voluntary for end users; see [NOTICE](NOTICE)).

These notices must remain preserved in source code, README, and each application's About screen (Appropriate Legal Notices).

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русская%20версия-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
