# Политика конфиденциальности / Privacy Policy

**Pharos Suite v2.0.0** (`PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`)  
Команда разработки / Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (организации `@team-ph4r0s`, `@ph4r0s-team`)  
Репозиторий / Repository: https://github.com/team-ph4r0s/PharosSuite

---

## Русская версия

### 1. Общие принципы

Приложения Pharos Suite строятся по принципу локальной обработки и минимизации данных. В обеих редакциях (`offline` и `standard`) во всех семи приложениях:

- нет телеметрии, аналитики, трекеров и рекламных идентификаторов;
- нет рекламы и SDK отчётов о сбоях;
- нет Firebase и Google Play Services;
- у команды разработки нет серверов сбора данных и нет доступа к вашим контактам, звонкам, сообщениям, событиям календаря, заметкам, будильникам или файлам.

### 2. Редакции сборки: `offline` и `standard`

1. **`offline`**
   - В итоговых манифестах всех семи приложений отсутствуют разрешения `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM` и `MANAGE_EXTERNAL_STORAGE`.
   - Приложения физически не могут устанавливать сетевые соединения.
   - Сетевые клиенты и криптографические библиотеки удалённых протоколов в `PharosFiles` (`jsch`, `smbj`, `bcprov`) полностью исключены из сборки.
   - Проверка обновлений в `offline` отключена на уровне кода и сборки.
   - Все данные, настройки, журналы и зашифрованные резервные копии остаются только на устройстве.
   - Для точных будильников и напоминаний (`PharosClock`, `PharosCalendar`) вместо `USE_EXACT_ALARM` используется управляемое пользователем разрешение `SCHEDULE_EXACT_ALARM`.

2. **`standard`**
   - Добавляются только разрешения `INTERNET` и `ACCESS_NETWORK_STATE`.
   - Сетевой доступ используется исключительно для действий, которые явно запускает или включает пользователь: E2EE-синхронизации с выбранным провайдером, подключения к пользовательским файловым серверам в `PharosFiles` и добровольной проверки релизов на GitHub.
   - По умолчанию облачная синхронизация и удалённые подключения выключены.
   - Локальный журнал **Network Audit Log** фиксирует исходящие обращения синхронизации и проверки обновлений (время, HTTP-метод, хост, очищенный путь без query-параметров и фрагментов, размер запроса и ответа, код статуса, длительность, тип провайдера, признак блокировки и краткую пометку об ошибке). Заголовки `Authorization`, cookie, токены, коды OAuth, пароли и содержимое данных в журнал не записываются.

### 3. Особенности приватности отдельных приложений

- **`PharosMessages`**: хранит и обрабатывает SMS/MMS строго локально на устройстве. Извлечение одноразовых кодов (OTP), правила фильтрации спама и карантин выполняются локально без обращения к внешним базам. На экране блокировки содержимое уведомлений скрывается. Встроенный офлайн-инспектор ссылок разбирает URL локально и никогда не выполняет автоматические HTTP-запросы или предзагрузку страниц.
- **`PharosFiles`**: в редакции `offline` работает только с локальной файловой системой и системным выбором файлов Android SAF (без сетевых библиотек). В редакции `standard` поддерживает SFTP, FTPS, FTP, WebDAV и SMB только к явно настроенным пользователем серверам: для FTPS применяется fail-closed проверка TLS, для SFTP — ключи SSH и проверка отпечатка хоста по схеме TOFU (Trust On First Use).
- **`PharosDialer`**: опциональная 3-уровневая запись звонков по умолчанию выключена и запускается только по явному действию пользователя с необходимыми разрешениями. Записи хранятся локально в зашифрованном контейнере `PHAR02` / `PHRK01` (ключ обёрнут в `AndroidKeyStore`) и никуда не отправляются. Пользователь обязан соблюдать законы своей юрисдикции о записи разговоров и при необходимости заранее получать согласие собеседников.

### 4. Облачная синхронизация (E2EE, только `standard`)

Перед отправкой в облако данные шифруются на устройстве в потоковый контейнер **`PHAR02`** (`AES-256-GCM`, 600 000 итераций `PBKDF2-HMAC-SHA256`, уникальные соль и базовый nonce, поблочная аутентификация AEAD). Облачный провайдер получает только шифротекст:

- **Google Drive** — изолированное пространство приложения `appDataFolder`, OAuth 2.0 с PKCE (в самостоятельных сборках без `PHAROS_GDRIVE_CLIENT_ID` доступен режим папки через SAF).
- **Яндекс Диск** — песочница `app:/` через OAuth 2.0 с PKCE либо WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — сервер по URL пользователя по HTTPS/TLS (пресеты ownCloud, Koofr, Hetzner Storage Box и произвольный HTTPS WebDAV).
- **Proton Drive** — локальный мост Android Storage Access Framework (SAF) через официальное приложение Proton Drive; прямые сетевые запросы к API Proton не выполняются.

### 5. Проверка обновлений (только `standard`)

В редакции `standard` доступна добровольная проверка новых версий через публичный API GitHub Releases (`api.github.com`, HTTPS без редиректов). Интервал по умолчанию составляет **7 дней**, его можно увеличить до **30 дней**, переключить на ручной режим или полностью отключить. Запрос отправляется без авторизации, без идентификаторов устройства, без cookie и без любых персональных данных (PII). В редакции `offline` проверка обновлений отсутствует.

### 6. Разрешения по приложениям (`src/main/AndroidManifest.xml`)

Таблица отражает базовый манифест (редакция `offline`). Редакция `standard` добавляет только `INTERNET` и `ACCESS_NETWORK_STATE`. В базовых манифестах всех семи приложений отсутствуют `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM` и `MANAGE_EXTERNAL_STORAGE`.

| Приложение | Разрешения Android | Назначение |
| --- | --- | --- |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Локальное управление контактами, отображение и добавление связанных дат (например, дней рождения) в календарь, тактильный отклик. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Роль звонилки по умолчанию: вызовы, журнал, определение имён контактов, фильтрация звонков, маршрутизация звука и Bluetooth, экран вызова, уведомления, опциональная локальная запись разговоров. |
| **PharosMessages** | `SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE` | Роль SMS/MMS-клиента по умолчанию: приём и отправка сообщений, локальное хранение, отображение имён контактов, уведомления со скрытием текста на экране блокировки, вибрация. |
| **PharosCalendar** | `READ_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Локальное чтение событий календаря и дней рождения из контактов, уведомления и точные напоминания, восстановление расписания после перезагрузки. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO` | Тактильный отклик и опциональная запись голосовых заметок локально на устройстве. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Будильники, таймеры, воспроизведение сигнала будильника в foreground-сервисе, полноэкранное окно срабатывания, восстановление расписания после перезагрузки. |
| **PharosFiles** | `VIBRATE` | Локальный файловый менеджер (через системный доступ Android SAF) и тактильный отклик. |

### 7. Внешняя ссылка поддержки

Единственная внешняя ссылка поддержки в приложениях — `https://app.lava.top/pharosteam`. Она открывается в системном браузере только после явного нажатия пользователя. Контакты, идентификаторы и данные приложения в переход не передаются.

### 8. Запрет системных резервных копий, удаление и экспорт

- Во всех семи приложениях установлены `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"` и `android:fullBackupContent="@xml/backup_rules"`. Домены `root`, `database`, `sharedpref`, `file` и `external` исключены из облачного бэкапа и переноса между устройствами.
- Удаление приложения удаляет его локальную базу данных, настройки и сохранённые учётные данные синхронизации (если использовалась редакция `standard`).
- Файлы, экспортированные пользователем через Android SAF (резервные копии `.phvault`, файлы vCard, `.ics` и т. п.), остаются под контролем пользователя и не удаляются автоматически при удалении приложения.

---

## English version

### 1. Core principles

Pharos Suite applications follow data minimization and local-first processing. In both editions (`offline` and `standard`) across all seven apps:

- zero telemetry, zero analytics, zero trackers, and zero advertising IDs;
- zero ads and zero crash-reporting SDKs;
- no Firebase and no Google Play Services;
- the maintainers operate no data-collection servers and have no access to your contacts, calls, messages, calendar events, notes, alarms, or files.

### 2. Build editions: `offline` vs `standard`

1. **`offline`**
   - Merged manifests across all seven apps declare zero `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`, and `MANAGE_EXTERNAL_STORAGE` permissions.
   - The apps cannot establish network connections.
   - Remote protocol libraries in `PharosFiles` (`jsch`, `smbj`, `bcprov`) are omitted completely from `offline` builds.
   - Update checking is disabled at build and runtime in `offline`.
   - All working data, preferences, logs, and encrypted backups remain strictly on the device.
   - Exact alarms and reminders (`PharosClock`, `PharosCalendar`) use user-controllable `SCHEDULE_EXACT_ALARM` instead of `USE_EXACT_ALARM`.

2. **`standard`**
   - Adds only `INTERNET` and `ACCESS_NETWORK_STATE`.
   - Network access is used solely for user-initiated or user-enabled actions: opt-in E2EE cloud sync, connections to user-configured servers in `PharosFiles`, and opt-in GitHub Releases update checks.
   - Cloud sync and remote connections are disabled by default.
   - A local **Network Audit Log** records outbound sync and update-check requests (timestamp, HTTP method, host, sanitized path with query parameters and fragments stripped, request/response byte counts, HTTP status code, duration, provider type, blocked flag, and a brief error note). `Authorization` headers, cookies, tokens, OAuth codes, passwords, and payload contents are never logged.

### 3. App-specific privacy behavior

- **`PharosMessages`**: stores and processes SMS/MMS strictly locally on the device. OTP extraction, spam rules, and quarantine run locally with zero external lookups. Notification previews are redacted on the lock screen. The built-in offline link inspector parses URLs locally and performs no automatic HTTP fetches or link previews.
- **`PharosFiles`**: in `offline`, operates purely on local storage and Android SAF document access with no networking dependencies. In `standard`, SFTP, FTPS, FTP, WebDAV, and SMB connect only to user-configured endpoints; FTPS uses fail-closed TLS verification, and SFTP supports SSH keys with TOFU (Trust On First Use) host key verification.
- **`PharosDialer`**: optional 3-tier call recording is off by default and runs only after explicit user opt-in and runtime permissions. Recordings are stored locally in encrypted `PHAR02` / `PHRK01` containers (key wrapped via `AndroidKeyStore`) and are never uploaded. You are responsible for complying with call-recording consent laws in your jurisdiction.

### 4. End-to-end encrypted cloud sync (`standard` only)

Before upload, data is encrypted on the device into the streaming **`PHAR02`** container (`AES-256-GCM`, `PBKDF2-HMAC-SHA256` with 600,000 iterations, random salt and base nonce, per-chunk AEAD authentication). Cloud providers receive ciphertext only:

- **Google Drive** — isolated `appDataFolder` via OAuth 2.0 with PKCE (self-built APKs without `PHAROS_GDRIVE_CLIENT_ID` can use Android SAF folder mode).
- **Yandex Disk** — isolated `app:/` sandbox via OAuth 2.0 with PKCE, or WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — user-supplied server URL over HTTPS/TLS (includes presets for ownCloud, Koofr, Hetzner Storage Box, and custom HTTPS WebDAV).
- **Proton Drive** — local Android Storage Access Framework (SAF) bridge through the official Proton Drive app; no direct API calls to Proton servers are performed.

### 5. Update checker (`standard` only)

The `standard` edition includes an opt-in check against the public GitHub Releases API (`api.github.com` over HTTPS with redirects disabled). The default interval is **7 days**, configurable up to **30 days**, manual-only, or disabled. Requests carry no authentication, no device identifiers, no cookies, and no PII. Update checking does not run in the `offline` edition.

### 6. Per-app permissions (`src/main/AndroidManifest.xml`)

The table below lists base manifest permissions (the `offline` edition). The `standard` edition adds only `INTERNET` and `ACCESS_NETWORK_STATE`. Base manifests across all seven apps declare zero `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`, and `MANAGE_EXTERNAL_STORAGE`.

| App | Android permissions | Purpose |
| --- | --- | --- |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Local contact management, reading/writing related calendar dates (such as birthdays), and haptic feedback. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Default dialer role: placing/answering calls, call history, caller name lookup, call screening, audio/Bluetooth routing, call UI, notifications, and optional local call recording. |
| **PharosMessages** | `SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE` | Default SMS/MMS role: receiving/sending messages, local storage, contact name lookup, lock-screen-redacted notifications, and haptics. |
| **PharosCalendar** | `READ_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Local calendar event reading, reading contact birthdays, notifications and exact reminders, and rescheduling after reboot. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO` | Haptic feedback and optional local voice memos stored on the device. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Alarms, timers, foreground media-playback alarm ringing, full-screen alert UI, waking the device, and rescheduling after reboot. |
| **PharosFiles** | `VIBRATE` | Local file browsing/management (via Android SAF document access) and haptic feedback. |

### 7. External support link

The sole external support link is `https://app.lava.top/pharosteam`. It opens in your system browser only after an explicit tap. No contacts, identifiers, or application data are attached.

### 8. Backup exclusions, uninstallation & export ownership

- All seven apps declare `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`. The `root`, `database`, `sharedpref`, `file`, and `external` domains are excluded from both system `cloud-backup` and `device-transfer`.
- Uninstalling an app deletes its private database, preferences, and any stored sync credentials (`standard` edition).
- Files exported through Android SAF (such as `.phvault` backups, vCard files, and `.ics` exports) remain under your control and are not deleted when an app is uninstalled.
