# Политика конфиденциальности / Privacy Policy

**Pharos Suite** (`PharosContacts`, `PharosDialer`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`)  
Разработчик / Maintainer: **Pharos Team** — https://github.com/team-ph4r0s/AtelierContacts

---

## Русская версия

### 1. Общие принципы

Приложения Pharos Suite созданы по принципу минимизации данных и локальной обработки на устройстве. Во всех шести приложениях:

- нет телеметрии, аналитики, трекеров и рекламных идентификаторов;
- нет SDK отчётов о сбоях;
- нет Firebase и Google Play Services;
- у Pharos Team нет серверов сбора данных и нет доступа к вашим контактам, звонкам, событиям календаря, заметкам, будильникам или файлам.

### 2. Варианты сборки: `offline` и `standard`

1. **`offline`**
   - В манифесте всех шести приложений отсутствуют разрешения `INTERNET`, `ACCESS_NETWORK_STATE` и `USE_EXACT_ALARM`.
   - Приложения физически не могут выполнять сетевые запросы.
   - Все данные, настройки, журналы и зашифрованные резервные копии остаются исключительно на устройстве.
   - Для точных напоминаний и будильников (`PharosCalendar`, `PharosClock`) вместо `USE_EXACT_ALARM` используется управляемое пользователем разрешение `SCHEDULE_EXACT_ALARM`.

2. **`standard`**
   - Добавляются только два разрешения: `INTERNET` и `ACCESS_NETWORK_STATE`.
   - Сетевой доступ используется исключительно для добровольной сквозной шифрованной (E2EE) синхронизации с провайдером, который явно выбрал и настроил пользователь.
   - По умолчанию синхронизация выключена, сетевые соединения не устанавливаются.
   - Перед отправкой в облако данные шифруются на устройстве в потоковый контейнер **`PHAR02`** с алгоритмом **`AES-256-GCM`** (уникальные соль и базовый nonce, проверка целостности каждого блока через AEAD). Облачный провайдер хранит только шифротекст.
   - Локальный журнал **Network Audit Log** фиксирует исходящие обращения синхронизации (время, HTTP-метод, хост, очищенный путь без query-параметров, объём отправленных и полученных байт, код ответа, длительность, тип провайдера, признак блокировки и краткую пометку об ошибке). Заголовки `Authorization`, cookie, токены, параметры запроса, фрагменты URL и содержимое данных в журнал не записываются.

### 3. Провайдеры синхронизации (только `standard`)

- **Google Drive** — изолированное пространство приложения `appDataFolder`, авторизация OAuth 2.0 с PKCE (в самостоятельных сборках без настроенного `PHAROS_GDRIVE_CLIENT_ID` доступен режим папки через системный SAF).
- **Яндекс Диск** — изолированная песочница `app:/` через OAuth 2.0 с PKCE либо WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — сервер по URL, указанному пользователем, с подключением по TLS/HTTPS (также доступны шаблоны ownCloud, Koofr, Hetzner Storage Box и произвольный HTTPS WebDAV).
- **Proton Drive** — локальный мост Android Storage Access Framework (SAF) через установленное официальное приложение Proton Drive; прямые сетевые запросы к API Proton не выполняются.

### 4. Разрешения по приложениям (`src/main/AndroidManifest.xml`)

Ниже перечислены все разрешения базового манифеста (сборка `offline`). Сборка `standard` добавляет к каждому приложению только `INTERNET` и `ACCESS_NETWORK_STATE`.

| Приложение | Разрешения Android | Назначение |
| --- | --- | --- |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Локальное управление контактами, отображение/добавление связанных дат в календаре (например, дней рождения), тактильный отклик. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Телефония по умолчанию: звонки, журнал вызовов, отображение имён контактов, фильтрация и управление вызовами, маршрутизация звука и Bluetooth-гарнитур, экран активного/входящего вызова, уведомления, опциональная локальная запись разговоров, вибрация. |
| **PharosCalendar** | `READ_CALENDAR`, `WRITE_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Локальное управление событиями, чтение дней рождения из контактов, уведомления и точные напоминания, восстановление расписания после перезагрузки устройства. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO` | Тактильный отклик и опциональная запись голосовых заметок локально на устройстве. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Будильники, таймеры и уведомления, пробуждение экрана/устройства при срабатывании, восстановление будильников после перезагрузки. |
| **PharosFiles** | `VIBRATE` | Локальный файловый менеджер (работает через разрешения и системный выбор папок/файлов Android SAF) и тактильный отклик. |

### 5. Запись звонков в `PharosDialer`

Функция записи разговоров (разрешения `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`) включается только по явному действию пользователя. Записи хранятся локально на устройстве и не передаются разработчикам или сторонним сервисам. Пользователь обязан соблюдать действующее законодательство своей юрисдикции о записи телефонных разговоров и при необходимости заранее получать согласие собеседников.

### 6. Внешняя ссылка поддержки

Единственная внешняя ссылка поддержки в приложениях — `https://app.lava.top/pharosteam`. Она открывается в системном браузере только после явного нажатия пользователя. Контакты, идентификаторы и любые данные приложения в переход не передаются.

### 7. Запрет системных облачных копий, удаление и экспорт

- Во всех шести приложениях установлены `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"` и `android:fullBackupContent="@xml/backup_rules"`. Домены `root`, `database`, `sharedpref`, `file` и `external` исключены как из системного облачного резервного копирования (`cloud-backup`), так и из прямого переноса между устройствами (`device-transfer`).
- Удаление приложения полностью удаляет его локальную базу данных, настройки и сохранённые учётные данные синхронизации (если использовалась сборка `standard`).
- Файлы, экспортированные пользователем через системный выбор файлов Android SAF (например, резервные копии `.phvault` и файлы vCard), остаются под полным контролем пользователя и не удаляются автоматически при удалении приложения.

---

## English version

### 1. Core principles

Pharos Suite applications follow data minimization and local-first processing. Across all six apps:

- zero telemetry, zero analytics, zero trackers, and zero advertising IDs;
- zero crash-reporting SDKs;
- no Firebase and no Google Play Services;
- Pharos Team operates no data-collection servers and has no access to your contacts, calls, calendar events, notes, alarms, or files.

### 2. Build flavors: `offline` vs `standard`

1. **`offline`**
   - Declares zero `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_EXACT_ALARM` permissions across all six apps.
   - Cannot initiate network requests.
   - All working data, preferences, logs, and encrypted backups remain strictly on the device.
   - For exact reminders and alarms (`PharosCalendar`, `PharosClock`), the apps use user-controllable `SCHEDULE_EXACT_ALARM` instead of `USE_EXACT_ALARM`.

2. **`standard`**
   - Adds only `INTERNET` and `ACCESS_NETWORK_STATE`.
   - Network access is used exclusively for opt-in end-to-end encrypted (E2EE) sync with the provider explicitly chosen and configured by the user.
   - Sync is disabled by default; no outbound connections are made until configured and enabled.
   - Before upload, data is encrypted on the device into the streaming **`PHAR02`** container using **`AES-256-GCM`** (random salt and base nonce, per-chunk AEAD authentication). Cloud providers store only ciphertext.
   - A local **Network Audit Log** records outbound sync requests (timestamp, HTTP method, host, sanitized path without query parameters, request/response byte counts, HTTP status code, duration, provider type, blocked flag, and a brief error note). `Authorization` headers, cookies, tokens, query parameters, URL fragments, and payload contents are never logged.

### 3. Sync providers (`standard` flavor only)

- **Google Drive** — isolated `appDataFolder` via OAuth 2.0 with PKCE (self-compiled builds without a configured `PHAROS_GDRIVE_CLIENT_ID` can use Android SAF folder mode instead).
- **Yandex Disk** — isolated `app:/` sandbox via OAuth 2.0 with PKCE, or WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — user-supplied server URL over TLS/HTTPS (includes presets for ownCloud, Koofr, Hetzner Storage Box, and custom HTTPS WebDAV).
- **Proton Drive** — Android Storage Access Framework (SAF) bridge using the official Proton Drive app's document provider; no direct API calls to Proton servers are performed.

### 4. Per-app permissions (`src/main/AndroidManifest.xml`)

The table below lists all permissions declared in each app's base manifest (the `offline` flavor). The `standard` flavor adds only `INTERNET` and `ACCESS_NETWORK_STATE` to each app.

| App | Android permissions | Purpose |
| --- | --- | --- |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Local contact management, reading/writing related calendar dates (such as birthdays), and haptic feedback. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Default dialer role: placing/answering calls, call history, caller name lookup, call screening and management, audio/Bluetooth routing, incoming/active call UI, notifications, optional local call recording, and haptics. |
| **PharosCalendar** | `READ_CALENDAR`, `WRITE_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Local event management, reading contact birthdays, notifications and exact reminders, and rescheduling reminders after device reboot. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO` | Haptic feedback and optional local voice memos recorded on the device. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Alarms, timers, notifications, waking the device when an alarm fires, and rescheduling alarms after reboot. |
| **PharosFiles** | `VIBRATE` | Local file browsing/management (via Android SAF document access) and haptic feedback. |

### 5. Call recording notice (`PharosDialer`)

Optional call recording (`RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`) runs only on explicit user action. Recordings stay strictly local on the device and are never transmitted to Pharos Team or third parties. You are responsible for complying with applicable call-recording laws in your jurisdiction and obtaining participant consent where required.

### 6. External support link

The sole external support link is `https://app.lava.top/pharosteam`. It opens in your system browser only after an explicit tap. No contacts, identifiers, or application data are attached to that link.

### 7. Backup exclusions, uninstallation & export ownership

- All six apps declare `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`. The `root`, `database`, `sharedpref`, `file`, and `external` domains are excluded from both system `cloud-backup` and `device-transfer`.
- Uninstalling an app deletes its private database, preferences, and any stored sync credentials (in the `standard` flavor).
- Files exported through Android's Storage Access Framework (such as `.phvault` backups and vCard files) remain under your control and are not deleted when an app is uninstalled.
