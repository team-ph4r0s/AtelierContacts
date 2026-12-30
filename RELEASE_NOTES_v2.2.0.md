# Pharos Suite v2.2.0

Release date: 2026-12-30 | `versionCode 4` · `versionName 2.2.0` | `minSdk 26` · `targetSdk 36` · `compileSdk 36` | License: GPL-3.0-or-later (§7(b))

[Русская версия](#русская-версия) · [English version](#english-version)

---

<a id="русская-версия"></a>

## Русская версия

Релиз **Pharos Suite v2.2.0** охватывает все **13 Gradle-модулей** монорепозитория [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite): **8 Android-приложений** и **5 общих библиотек ядра**, с выпуском **15 подписанных релизных R8 APK** (8 `standard` + 7 `offline`). Все модули работают без телеметрии, аналитики, рекламы, crash-репортеров, Firebase и Google Play Services.

### Состав пакета (8 приложений, `versionCode 4`, `versionName 2.2.0`)

| Приложение | Модуль / Package | Акцент | Редакции |
| --- | --- | --- | --- |
| **PharosSuite** | `:app-suite` (`team.pharos.suite`) | `#0F4C81` | только `standard` (необязательный каталог и проверяемый установщик обновлений для всех приложений пакета) |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `#1D5BD6` | `standard`, `offline` |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `#0B7550` | `standard`, `offline` |
| **PharosMessages** | `:app-messages` (`team.pharos.messages`) | `#2563EB` | `standard`, `offline` |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `#0B7A8C` | `standard`, `offline` |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `#9C580C` | `standard`, `offline` |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `#3B4FD8` | `standard`, `offline` |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `#334155` | `standard`, `offline` |

### Основные изменения по приложениям

- **PharosFiles (`:app-files`, `:core:crypto`):**
  - **Живые шифрованные файловые сейфы (в стиле Cryptomator):** новый движок `DirectoryVaultEngine` с шардированным хранилищем (`d/<2-hex>/<62-hex>`), метаданными `vault.pharos.json` (64-байтный мастер-ключ, защищённый PBKDF2-HMAC-SHA256 / AES-256-GCM с привязкой AAD), шифрованием имён и каталогов (`.phd`) и потоковым форматом файлов `PHRK02` (56-байтный заголовок, HKDF-SHA256, выбор шифра: `AES-256-GCM`, ГОСТ Р 34.12-2015 «Кузнечик» или каскад `AES-256-GCM + Кузнечик`). Поддерживаются работа прямо внутри открытого сейфа, биометрическая разблокировка, автоблокировка, смена пароля и перенос старых архивов `.phvault`.
  - **Системный провайдер без открытого текста (`PharosVaultDocumentsProvider`):** опциональное подключение разблокированных сейфов к системному выбору файлов Android через потоковые каналы (`ParcelFileDescriptor.createReliablePipe`) без записи временных расшифрованных файлов на диск; заблокированные сейфы не раскрывают ни имена, ни списки файлов, ни содержимое.
  - **Обновлённый обзор файлов и управление хранилищем:** раздел «Недавние» (`FilesRecentsHub`), фильтры по категориям, шкала занятости, боковая панель томов (внутренняя память, SD-карты, USB OTG), строка пути (breadcrumbs) и вкладка «Сеть» (`standard`). Добавлены опциональный доступ ко всем файлам (`MANAGE_EXTERNAL_STORAGE` — строго только в `:app-files`, с полным резервным режимом SAF), отменяемая очередь копирования/перемещения (`FileTransferQueue`), 30-дневная корзина (`FilesTrashManager`), панель групповых действий и быстрый предпросмотр с приоритетным открытием через Arca.
- **PharosMessages (`:app-messages`):**
  - **Живой приём SMS/MMS и дедупликация `+7`/`8`:** мгновенное обновление списка чатов и открытой переписки (`MessagesChangeBus` и живые `ContentObserver`), канонический запрос бесед с пакетным определением и кэшированием контактов, объединение дублирующихся веток `+7`/`8` с корректной маршрутизацией, очищенные заголовки контактов.
  - **Проверка подлинности Arca:** баннер во входящих (`ArcaInboxBanner`) предупреждает об отсутствии Arca или неофициальной подписи; перед копированием байтов недоверенного MMS-вложения выполняется предварительная проверка установленного Arca и его закреплённого сертификата.
- **PharosNotes (`:app-notes`):**
  - **Полноценный набор возможностей уровня Easy Notes:** быстрое создание заметок, интерактивные чек-листы на карточках с перетаскиванием, цветовые оттенки карточек, стили бумаги, пресеты шрифтов, векторные значки, встроенные напоминания, виджеты главного экрана с глубокими ссылками и офлайн-распознавание текста с фото (OCR) без доступа в сеть.
  - **Голосовые заметки, граф связей и защита закрытых заметок:** доработанный плеер голосовых заметок с интерактивной волной, подсветка совпадений при поиске, история версий, полировка графа и обратных ссылок, безопасный экспорт в Markdown/HTML/PDF (санитизация вложенных небезопасных URI). Для закрытых (locked) заметок открытый текст и теги очищаются до сериализации синхронизации, а сами заметки исключены из поиска, списка тегов, вики-ссылок, графа и автодополнения.
- **PharosContacts (`:app-contacts`):**
  - Живой наблюдатель контактов (`ContentObserver`), поиск по T9 и форматам `+7`/`8`, быстрая алфавитная прокрутка, объединённый раздел переноса `TransferHub` (vCard, QR-визитки, импорт с SIM, шифрованная копия; дублирующий экран `VaultBackup` удалён), усиленные проверки редактора, корзины и виджетов.
- **PharosDialer (`:app-dialer`):**
  - Живое обновление журнала вызовов и контактов, группировка недавних с учётом `+7`/`8`, ускоренная клавиатура T9, честные уровни поддержки записи вызовов для разных устройств, перенос расчёта звуковой волны с главного потока и обезличенные уведомления записи на экране блокировки.
- **PharosCalendar (`:app-calendar`):**
  - Живые наблюдатели календаря, быстрый ввод событий на русском и английском языках, ускоренная тепловая карта года и поиск свободных окон, усиленные движки часовых поясов (DST) и правил повторения (`RRULE`), надёжный обмен `.ics`, напоминания и виджеты.
- **PharosClock (`:app-clock`):**
  - Интерактивный ползунок времени в мировых часах, усиленный планировщик будильников (`AlarmScheduler`), доработанные таймеры, секундомер, экран срабатывания и восстановление после перезагрузки.
- **PharosSuite (`:app-suite`):**
  - Обновлённый каталог приложений для `v2.2.0` и более понятные тексты проверки целостности и подписей; более строгая привязка загрузок, редиректов и ссылок к `team-ph4r0s`, проверка канонического пути кэша установщика, строгие 128-битные nonce сессий и отклонение APK с `versionCode <= 0` либо `offline`-сборок с `INTERNET` или `ACCESS_NETWORK_STATE`.
- **Ядро, локализация и проверка качества (`:core:design`, `:core:sync`, все 13 модулей):**
  - Мгновенная реакция интерфейса на смену языка и корректные формы множественного числа RU/EN (`plurals.xml`) во всех приложениях; поддержка сниженного движения (`PharosMotion`), зеркалируемые RTL-иконки (`AutoMirrored`), очистка 435 неиспользуемых ресурсов и разбиение крупных экранов на модули до 800 строк.
  - В `:core:sync`: типизированные локализованные ошибки `SyncError`, единый `WebDavPreset` с очищаемыми `CharArray`-буферами паролей, привязка OAuth PKCE по RFC 8252 и маскирование токенов, путей и паролей без показа сырых исключений в интерфейсе.
  - Усиление безопасности во всех 13 модулях: `PharosPrivacyShield` (`FLAG_SECURE`) на всех отдельных диалогах ввода паролей, сейфов, копий, удалённых подключений и SSH-ключей; очистка буферов предпросмотра и временных файлов передачи без перехода по symlink; сохранение `allowBackup="false"`, `usesCleartextTraffic="false"` и исключений `<device-transfer>` во всех 8 приложениях.
  - **Двухпроходное тестирование на реальном устройстве (OnePlus 8 Pro):** по итогам 1-го прохода исправлены 21 визуальный дефект обрезки, контрастности и вёрстки (светлая/тёмная темы, масштаб шрифта `1.0x` и `1.15x`); 2-й проход подтвердил все 21 исправление (0 остаточных визуальных дефектов, 0 падений, активный `FLAG_SECURE` на 8/8 приложений).

### Редакции `standard` и `offline`

- **`offline` (7 основных приложений):** полностью изолированная сборка без разрешений `INTERNET` и `ACCESS_NETWORK_STATE` и без сетевых библиотек в итоговом APK.
- **`standard` (7 основных приложений + `PharosSuite`):** добавляет добровольную E2EE-синхронизацию, проверку обновлений без PII и (в `PharosFiles`) удалённые протоколы SFTP/FTPS/FTP/WebDAV/SMB.
- **Обновление `offline`-приложений через `PharosSuite`:** необязательный хаб `PharosSuite` (только `standard`) позволяет проверять и устанавливать обновления для `offline`-приложений, не выдавая им разрешение `INTERNET`. Перед установкой проверяются контрольная сумма `SHA256SUMS.txt`, закреплённый сертификат подписи, совпадение `packageName`, отсутствие отката `versionCode` и отсутствие сетевых разрешений в `offline`-APK. Ручная загрузка APK из релизов GitHub по-прежнему полностью поддерживается.
- Разрешение `MANAGE_EXTERNAL_STORAGE` является опциональным и объявлено исключительно в `PharosFiles` (остальные 7 приложений его не запрашивают).

### Размеры APK и проверка подлинности

<!-- SIZES_TBD_W40 -->
Точные проверенные размеры подписанных релизных R8 APK для `v2.2.0` (`versionCode 4`) будут добавлены сразу после финальной релизной сборки.

| Приложение | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosSuite** (`app-suite-standard-release.apk`) | _после релизной сборки_ | — |
| **PharosContacts** (`app-contacts-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosDialer** (`app-dialer-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosMessages** (`app-messages-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosCalendar** (`app-calendar-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosNotes** (`app-notes-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosClock** (`app-clock-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |
| **PharosFiles** (`app-files-*-release.apk`) | _после релизной сборки_ | _после релизной сборки_ |

1. Проверить контрольные суммы:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Проверить подпись APK (`apksigner` из Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Ожидаемый отпечаток SHA-256 сертификата подписи релиза Pharos Suite:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

Отдельный закреплённый отпечаток SHA-256 сертификата подписи **Arca** (`org.arca.viewer`):

```text
3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E
```

### Документация

- Подробности: [CHANGELOG.md](CHANGELOG.md), [docs/EDITIONS.md](docs/EDITIONS.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### Лицензия, атрибуция (GPL-3.0-or-later §7(b)) и поддержка

Распространяется под **GPL-3.0-or-later** с дополнительными условиями **Section 7(b)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE). Форки и производные работы обязаны сохранять уведомления об авторских правах и следующую атрибуцию:

- Репозиторий: `https://github.com/team-ph4r0s/PharosSuite`
- Разработчики: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (аккаунты организации: `@team-ph4r0s`, `@ph4r0s-team`)
- Добровольная поддержка проекта: `https://app.lava.top/pharosteam`

---

<a id="english-version"></a>

## English version

**Pharos Suite v2.2.0** updates all **13 Gradle modules** in the [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) monorepo (**8 Android applications** and **5 shared core libraries**), shipping **15 signed R8 release APKs** (8 `standard` + 7 `offline`). Every module ships with zero telemetry, zero analytics, zero ads, zero crash reporting SDKs, no Firebase, and no Google Play Services.

### Applications (8 apps, `versionCode 4`, `versionName 2.2.0`)

| App | Module / Package | Accent | Editions |
| --- | --- | --- | --- |
| **PharosSuite** | `:app-suite` (`team.pharos.suite`) | `#0F4C81` | `standard` only (optional hub and verified release updater for all suite apps) |
| **PharosContacts** | `:app-contacts` (`team.pharos.contacts`) | `#1D5BD6` | `standard`, `offline` |
| **PharosDialer** | `:app-dialer` (`team.pharos.dialer`) | `#0B7550` | `standard`, `offline` |
| **PharosMessages** | `:app-messages` (`team.pharos.messages`) | `#2563EB` | `standard`, `offline` |
| **PharosCalendar** | `:app-calendar` (`team.pharos.calendar`) | `#0B7A8C` | `standard`, `offline` |
| **PharosNotes** | `:app-notes` (`team.pharos.notes`) | `#9C580C` | `standard`, `offline` |
| **PharosClock** | `:app-clock` (`team.pharos.clock`) | `#3B4FD8` | `standard`, `offline` |
| **PharosFiles** | `:app-files` (`team.pharos.files`) | `#334155` | `standard`, `offline` |

### Key changes by app

- **PharosFiles (`:app-files`, `:core:crypto`):**
  - **Cryptomator-style live encrypted directory vaults:** new `DirectoryVaultEngine` with sharded ciphertext storage (`d/<2-hex>/<62-hex>`), authenticated `vault.pharos.json` metadata (64-byte master key wrapped via PBKDF2-HMAC-SHA256 / AES-256-GCM with AAD binding), encrypted filenames and directory pointers (`.phd`), and `PHRK02` 56-byte streaming file containers (`.phf`, HKDF-SHA256 subkeys, selectable `AES-256-GCM`, GOST R 34.12-2015 Kuznyechik, or `AES-256-GCM + Kuznyechik` cascade). Supports live in-place browsing, biometric unlock, auto-lock, password rotation, and migration from legacy `.phvault` archives.
  - **Zero-plaintext system file picker integration (`PharosVaultDocumentsProvider`):** opt-in Android `DocumentsProvider` streaming reads and writes through `ParcelFileDescriptor.createReliablePipe` with zero plaintext temporary files on disk; locked vaults never expose filenames, listings, sizes, or streams.
  - **Google Files-style browsing & storage tools:** Recents hub (`FilesRecentsHub`), category filters, storage breakdown bar, multi-volume drawer (internal storage, SD cards, USB OTG), breadcrumbs, and a dedicated Network tab (`standard`). Adds optional all-files access (`MANAGE_EXTERNAL_STORAGE`, strictly limited to `:app-files` with full SAF fallback), a cancellable `FileTransferQueue`, a 30-day recoverable Trash (`FilesTrashManager`), multi-select action bar, and quick preview with Arca-first safe opening.
- **PharosMessages (`:app-messages`):**
  - **Live incoming SMS/MMS & `+7`/`8` deduplication:** real-time thread and conversation updates (`MessagesChangeBus` and live `ContentObserver`s), canonical conversations query with batched contact resolution and caching, `+7`/`8` duplicate thread merging with accurate routing, and clean contact headers.
  - **Arca verification:** an actionable inbox banner (`ArcaInboxBanner`) warns when Arca is missing or signed with an unofficial key; preflight signature verification runs before staging any untrusted MMS attachment bytes.
- **PharosNotes (`:app-notes`):**
  - **Full Easy Notes parity:** quick-create flows, inline card checklists with drag-and-drop reordering, card color tints, paper styles, font presets, vector badges, built-in reminders, home widgets with deep links, and offline on-device OCR from photos.
  - **Voice memos, link graph & locked-note hardening:** upgraded inline voice memo player with interactive waveform scrubbing and playback speed, search highlights, revision history, polished backlinks and graph view, and safe Markdown/HTML/PDF export (nested unsafe URI sanitization). Locked notes scrub plaintext and tags before sync wire serialization and are excluded from search, tag lists, wikilinks, graph nodes, and editor autocomplete.
- **PharosContacts (`:app-contacts`):**
  - Live contacts `ContentObserver`, T9 and `+7`/`8` lookup, fast alphabetic scrubber, unified `TransferHub` (vCard, QR cards, SIM import, encrypted backup; duplicate `VaultBackup` route retired), and hardened editor, hygiene, trash, and widget flows.
- **PharosDialer (`:app-dialer`):**
  - Live call-log and contacts observers, `+7`/`8` recents grouping, fast T9 dialpad, aligned honest call-recording device tiers, off-main-thread waveform rendering, and redacted lock-screen recording notifications.
- **PharosCalendar (`:app-calendar`):**
  - Live calendar observers, RU/EN quick event entry parsing, optimized year heatmap and free-slot finder, hardened DST and `RRULE` engines, reliable `.ics` transfer, reminders, and widgets.
- **PharosClock (`:app-clock`):**
  - Interactive world-clock time scrubber, hardened `AlarmScheduler`, refined timers, stopwatch, ringing screen, and reboot recovery.
- **PharosSuite (`:app-suite`):**
  - Refreshed `v2.2.0` catalog metadata and clearer integrity/signature messaging; stricter `team-ph4r0s` URL and redirect pinning, canonical installer cache containment, strict 128-bit session nonces, and rejection of `versionCode <= 0` or `offline` APKs requesting `INTERNET` or `ACCESS_NETWORK_STATE`.
- **Shared core, localization & live QA (`:core:design`, `:core:sync`, all 13 modules):**
  - Live locale reactivity and complete EN/RU pluralization (`plurals.xml`) across apps; reduced-motion support (`PharosMotion`), RTL-safe `AutoMirrored` chevrons, 435 dead resources purged, and large UI screens split into focused `<= 800` LOC modules.
  - `:core:sync` adds typed localized `SyncError` reporting, unified `WebDavPreset` with wipeable `CharArray` credentials, RFC 8252 OAuth PKCE callback/state binding, and redaction of tokens, paths, and passphrases without leaking raw exceptions to UI.
  - Suite-wide security hardening across all 13 modules: `PharosPrivacyShield` (`FLAG_SECURE`) enforced on all separate passphrase, vault, archive, backup, remote-connection, and SSH-key dialogs; zeroed preview buffers and symlink-safe temp sweeps; `allowBackup="false"`, `usesCleartextTraffic="false"`, and `<device-transfer>` exclusions verified across all 8 apps.
  - **Two-pass live device QA (OnePlus 8 Pro):** Pass 1 audited all 8 apps across light/dark themes and `1.0x`/`1.15x` font scales, fixing 21 visual truncation, contrast, and layout defects; Pass 2 verified all 21 fixes with 0 residual defects, 0 runtime crashes, and `FLAG_SECURE` active on 8/8 apps.

### Editions (`standard` vs `offline`)

- **`offline` (7 core apps):** strictly offline builds with zero `INTERNET` and `ACCESS_NETWORK_STATE` permissions and no networking libraries bundled in the APK.
- **`standard` (7 core apps + `PharosSuite`):** adds opt-in E2EE cloud sync, zero-PII GitHub release checks, and (in `PharosFiles`) SFTP/FTPS/FTP/WebDAV/SMB remote connections.
- **Updating `offline` apps via `PharosSuite`:** the optional `PharosSuite` hub (`standard` only) checks and installs updates for both `standard` and `offline` apps without granting `INTERNET` to `offline` builds. Every install verifies `SHA256SUMS.txt` in constant time, checks the pinned single-signer certificate, enforces exact `packageName` and non-downgrade `versionCode`, and rejects any `offline` APK declaring network permissions. Manual APK downloads from GitHub Releases remain fully supported.
- `MANAGE_EXTERNAL_STORAGE` is optional and declared exclusively in `PharosFiles` (none of the other 7 apps request it).

### APK sizes & verification

<!-- SIZES_TBD_W40 -->
Verified signed R8 release APK sizes for `v2.2.0` (`versionCode 4`) will be recorded right after the final release build.

| App | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosSuite** (`app-suite-standard-release.apk`) | _pending release build_ | — |
| **PharosContacts** (`app-contacts-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosDialer** (`app-dialer-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosMessages** (`app-messages-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosCalendar** (`app-calendar-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosNotes** (`app-notes-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosClock** (`app-clock-*-release.apk`) | _pending release build_ | _pending release build_ |
| **PharosFiles** (`app-files-*-release.apk`) | _pending release build_ | _pending release build_ |

1. Verify checksums:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Verify APK signature (`apksigner` from Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Expected Pharos Suite release signing certificate SHA-256 fingerprint:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

Separate pinned **Arca** (`org.arca.viewer`) signing certificate SHA-256 fingerprint:

```text
3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E
```

### Documentation

- Further reading: [CHANGELOG.md](CHANGELOG.md), [docs/EDITIONS.md](docs/EDITIONS.md), [SECURITY_AUDIT.md](SECURITY_AUDIT.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### License, attribution (GPL-3.0-or-later §7(b)) & support

Licensed under **GPL-3.0-or-later** with **Section 7(b) Additional Terms** — see [LICENSE](LICENSE) and [NOTICE](NOTICE). Forks and derivative works must preserve copyright notices and the following attribution:

- Repository: `https://github.com/team-ph4r0s/PharosSuite`
- Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (org accounts: `@team-ph4r0s`, `@ph4r0s-team`)
- Voluntary support: `https://app.lava.top/pharosteam`
