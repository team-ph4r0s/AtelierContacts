# Политика конфиденциальности / Privacy Policy

**Pharos Suite v2.2.0** (`versionCode 4`, `versionName 2.2.0` — `PharosSuite`, `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`)  
Команда разработки / Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (организации `@team-ph4r0s`, `@ph4r0s-team`)  
Репозиторий / Repository: https://github.com/team-ph4r0s/PharosSuite

---

## Русская версия

### 1. Общие принципы

Приложения Pharos Suite строятся по принципу локальной обработки и минимизации данных. В обеих редакциях (`offline` и `standard`) во всех восьми приложениях (включая `PharosSuite`):

- нет телеметрии, аналитики, трекеров и рекламных идентификаторов;
- нет рекламы и SDK отчётов о сбоях;
- нет Firebase и Google Play Services;
- у команды разработки нет серверов сбора данных и нет доступа к вашим контактам, звонкам, сообщениям, событиям календаря, заметкам, будильникам или файлам.

### 2. Редакции сборки: `offline` и `standard`

1. **`offline`**
   - В итоговых манифестах всех семи приложений отсутствуют разрешения `INTERNET`, `ACCESS_NETWORK_STATE` и `USE_EXACT_ALARM` (**`0` активных сетевых разрешений**). Опциональное разрешение `MANAGE_EXTERNAL_STORAGE` объявлено **строго только в `PharosFiles`** для полноценной локальной работы с файлами и живыми директориями-сейфами, не является обязательным для запуска (работает резервный режим Android SAF) и отсутствует в остальных 7 приложениях.
   - Приложения физически не могут устанавливать сетевые соединения.
   - Сетевые клиенты и криптографические библиотеки удалённых протоколов в `PharosFiles` (`jsch`, `smbj`, `bcprov`) полностью исключены из сборки.
   - Проверка обновлений в `offline` отключена на уровне кода и сборки.
   - Все данные, настройки, журналы и зашифрованные резервные копии остаются только на устройстве.
   - Для точных будильников и напоминаний (`PharosClock`, `PharosCalendar`, `PharosNotes`) вместо `USE_EXACT_ALARM` используется управляемое пользователем разрешение `SCHEDULE_EXACT_ALARM`.

2. **`standard`**
   - Добавляются только разрешения `INTERNET` и `ACCESS_NETWORK_STATE`.
   - Сетевой доступ используется исключительно для действий, которые явно запускает или включает пользователь: E2EE-синхронизации с выбранным провайдером, подключения к пользовательским файловым серверам в `PharosFiles` и добровольной проверки релизов на GitHub.
   - По умолчанию облачная синхронизация и удалённые подключения выключены.
   - Локальный журнал **Network Audit Log** фиксирует исходящие обращения синхронизации и проверки обновлений (время, HTTP-метод, хост, очищенный путь без query-параметров и фрагментов, размер запроса и ответа, код статуса, длительность, тип провайдера, признак блокировки и краткую пометку об ошибке). Заголовки `Authorization`, cookie, токены, коды OAuth, пароли и содержимое данных в журнал не записываются.

### 3. Особенности приватности отдельных приложений

- **`PharosMessages`**: хранит и обрабатывает SMS/MMS строго локально на устройстве (с уведомлением об исключительности роли `ROLE_SMS`), отслеживает входящие SMS в реальном времени через `ContentObserver`, подставляет имена контактов и объединяет дублирующиеся диалоги `+7` / `8` локально. Извлечение одноразовых кодов (OTP), правила фильтрации спама и карантин выполняются локально без обращения к внешним базам. На экране блокировки содержимое уведомлений скрывается. Встроенный офлайн-инспектор ссылок разбирает URL локально и никогда не выполняет автоматические HTTP-запросы или предзагрузку страниц. **Открытие MMS-вложений только через Arca включено по умолчанию**: перед копированием во временный каталог `cacheDir/mms_handoff/` (лимит 32 МиБ, автоудаление через 5 минут) выполняется предварительная проверка подписи `org.arca.viewer`, после чего файл передаётся в Arca (безопасные парсеры на Rust + эфемерная Wasm-песочница без импортов + Android `isolatedProcess`, 0 разрешений, только офлайн) без декодирования в основном процессе. Для этого режима необходимо установить Arca (через `PharosSuite` или GitHub Releases); при отсутствии Arca или неофициальной подписи в списке диалогов отображается **баннер проверки Arca**. Опциональный резервный режим (при отключении «только Arca») направляет вложения в `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `exported="false"`, без сети и записи на диск) для базовой проверки сигнатур, скриптов/макросов, MIME и bidi-символов, перекодирования безопасных изображений в PNG без EXIF (`<= 768 px / 512 КиБ`) и блокировки опасных или неподдерживаемых Office/PDF/ZIP; резервный режим не заявляет защиту от ошибок ядра ОС.
- **`PharosFiles`**: поддерживает раздел «Недавние» с категориями, 30-дневную корзину, отменяемую очередь передач и опциональный доступ ко всем файлам (`MANAGE_EXTERNAL_STORAGE` — **строго только в `PharosFiles`**, с резервным режимом Android SAF и поддержкой SD/OTG-томов). В редакции `offline` работает полностью локально без сетевых библиотек. **Живые зашифрованные директории-сейфы в стиле Cryptomator** (`PHRK02`, биометрическая разблокировка, автоблокировка) могут по выбору пользователя публиковаться через системный `PharosVaultDocumentsProvider` (`MANAGE_DOCUMENTS`): заблокированные сейфы не раскрывают ни имена файлов, ни содержимое, а чтение и запись разблокированных файлов идут потоково через каналы (`ParcelFileDescriptor.createReliablePipe`) без записи открытого текста во временные файлы на диске. Открытие документов и вложений только через **Arca** (`org.arca.viewer`, проверка закреплённой подписи) включено по умолчанию; при отсутствии Arca или неофициальной подписи выводится предупреждение. Зашифрованные архивы `.phvault` и сейфы `PHRK02` поддерживают выбор шифра: `AES-256-GCM` (`PHAR02` / `PHRK02`), **ГОСТ Р 34.12-2015 «Кузнечик» (Kuznyechik)** (`PHAR03` / `PHRK02`, CTR + Encrypt-then-MAC `HMAC-SHA256`, RFC 7801) и **каскад `AES-256-GCM + Кузнечик`** (`PHAR03` / `PHRK02`, независимые ключи HKDF-SHA256). В редакции `standard` поддерживает SFTP, FTPS, FTP, WebDAV и SMB только к явно настроенным пользователем серверам: для FTPS применяются `TLSv1.3`/`TLSv1.2`, проверка имени хоста `HTTPS`, `PBSZ 0` / `PROT P` строго до `USER`/`PASS` и защита от CRLF/NUL-инъекций; секреты хранятся только в `AndroidKeyStore`, не подставляются в форму редактирования и маскируются функцией `redactSensitiveUrlAndText`; для открытого FTP и режима SMB только с подписью (без шифрования SMB3) выводятся явные янтарные предупреждения; для SFTP — ключи SSH и проверка отпечатка хоста по схеме TOFU (Trust On First Use).
- **`PharosDialer`**: опциональная 3-уровневая запись звонков по умолчанию выключена и запускается только по явному действию пользователя с необходимыми разрешениями и после обязательного подтверждения юридического уведомления (включая правила автозаписи с атомарным обновлением и 10-секундную диагностику). Записи хранятся локально в зашифрованном контейнере `PHAR02` / `PHRK01` (ключ обёрнут в `AndroidKeyStore`) и никуда не отправляются. Запись без согласия или уведомления собеседников может быть незаконной в зависимости от юрисдикции и ведётся исключительно на риск и под ответственность пользователя.
- **`PharosNotes`**: локальные заметки в стиле Easy Notes (быстрое создание, интерактивные чек-листы, стили бумаги, напоминания и виджеты главного экрана) и встроенные голосовые заметки (интерактивная волновая шкала из 48 столбцов, скорость `1× / 1.5× / 2×`, захват амплитуды при записи) хранятся строго на устройстве. В заблокированных (зашифрованных) заметках открытый текст и теги очищаются при формировании доменной модели (`NotesRepository`), а воспроизведение и доступ к аудиовложениям ограничены. Для неголосовых файловых вложений **открытие только через Arca** (`org.arca.viewer`, проверка закреплённой подписи) включено по умолчанию. Перед записью требуется обязательное подтверждение юридического уведомления: запись голоса без согласия или уведомления участников может нарушать местные законы и ведётся исключительно на риск и под ответственность пользователя.

### 4. Облачная синхронизация (E2EE, только `standard`)

Перед отправкой в облако данные шифруются на устройстве в потоковый контейнер **`PHAR02`** (`AES-256-GCM`, 600 000 итераций `PBKDF2-HMAC-SHA256`, уникальные соль и базовый nonce, поблочная аутентификация AEAD). Облачный провайдер получает только шифротекст:

- **Google Drive** — изолированное пространство приложения `appDataFolder`, OAuth 2.0 с PKCE (в самостоятельных сборках без `PHAROS_GDRIVE_CLIENT_ID` доступен режим папки через SAF).
- **Яндекс Диск** — песочница `app:/` через OAuth 2.0 с PKCE либо WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — сервер по URL пользователя по HTTPS/TLS (пресеты ownCloud, Koofr, Hetzner Storage Box и произвольный HTTPS WebDAV).
- **Proton Drive** — локальный мост Android Storage Access Framework (SAF) через официальное приложение Proton Drive; прямые сетевые запросы к API Proton не выполняются.

### 5. Проверка обновлений и хаб `PharosSuite` (только `standard`)

В редакции `standard` каждого из 7 основных приложений доступна добровольная проверка новых версий через публичный API GitHub Releases (`api.github.com`, HTTPS без редиректов). Интервал по умолчанию составляет **7 дней**, его можно увеличить до **30 дней**, переключить на ручной режим или полностью отключить. Запрос отправляется без авторизации, без идентификаторов устройства, без cookie и без любых персональных данных (PII). В редакции `offline` встроенная проверка обновлений отсутствует.

Опциональное приложение-хаб **`PharosSuite`** (поставляется только в редакции `standard`) позволяет проверять и устанавливать обновления для всех 7 приложений, **включая `offline`-редакции**, не наделяя `offline`-приложения разрешением `INTERNET`. В каталог также добавлен отдельный офлайн-просмотрщик **`Arca`** (`team-ph4r0s/arca`, `org.arca.viewer`, 0 разрешений, только офлайн, ссылка `pharos-suite://app/arca`), проверяемый по `.apk.sha256` и **отдельному закреплённому сертификату подписи** (`3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`).

- **Разрешения `PharosSuite`:** базовый манифест `app-suite/src/main/AndroidManifest.xml` не содержит ни одного разрешения. В `app-suite/src/standard/AndroidManifest.xml` объявлены только `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES` и `POST_NOTIFICATIONS`.
- **Список разрешённых хостов GitHub (HTTPS, `usesCleartextTraffic="false"`):**
  - `api.github.com` — метаданные релизов и список последних версий;
  - `github.com` — только начальный путь `/team-ph4r0s/<repo>/releases/download/<tag>/<file>` без query-параметров, фрагментов и userinfo;
  - `objects.githubusercontent.com` — CDN-редирект GitHub для загрузки релизных файлов;
  - `release-assets.githubusercontent.com` — CDN-редирект GitHub для загрузки релизных файлов.
- **Отсутствие PII и cookie:** запросы выполняются без авторизации, токенов, cookie, идентификаторов устройства и пользовательских данных. Используется статический `User-Agent` (`PharosUpdater/1.0` для проверок API, `PharosSuite/2.1` для загрузки файлов).
- **Локальный `NetworkAuditLogger`:** каждая попытка запроса к API (`UPDATE_CHECK`) и загрузки `SHA256SUMS.txt` / APK (`SUITE_UPDATER`) записывается локально (время, метод `GET`, хост, очищенный путь без query-параметров и фрагментов, размер ответа, HTTP-статус, длительность, признак блокировки и краткая пометка об ошибке). Заголовки `Authorization`, cookie, токены и содержимое файлов в журнал не попадают.
- **Локальный кэш и временные файлы:** метаданные публичных релизов кэшируются локально в `release_cache.json` (лимит `512 KiB`). Загруженные APK проходят проверку SHA-256 и закреплённого сертификата подписи (плюс проверку отсутствия `INTERNET` для `offline`-сборок) и удаляются из временного каталога `pharos_downloads` после завершения, отмены или ошибки установки.

### 6. Разрешения по приложениям (`src/main/AndroidManifest.xml`)

Таблица отражает базовый манифест (редакция `offline`). Редакция `standard` для 7 основных приложений добавляет только `INTERNET` и `ACCESS_NETWORK_STATE`. В базовых манифестах всех восьми приложений отсутствуют `INTERNET`, `ACCESS_NETWORK_STATE` и `USE_EXACT_ALARM`; опциональное разрешение `MANAGE_EXTERNAL_STORAGE` объявлено строго только в `PharosFiles` (с резервным режимом Android SAF).

| Приложение | Разрешения Android | Назначение |
| --- | --- | --- |
| **PharosSuite** *(только `standard`)* | Базовый манифест: нет. `standard`: `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `POST_NOTIFICATIONS` | Опциональный хаб и центр обновлений: запросы к allowlist-хостам GitHub, проверка состояния сети, передача проверенных APK в `PackageInstaller.Session`, опциональные уведомления об обновлениях. |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Локальное управление контактами, отображение и добавление связанных дат (например, дней рождения) в календарь, тактильный отклик. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Роль звонилки по умолчанию: вызовы, журнал, определение имён контактов, фильтрация звонков, маршрутизация звука и Bluetooth, экран вызова, уведомления, опциональная локальная запись разговоров. |
| **PharosMessages** | `SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE` | Роль SMS/MMS-клиента по умолчанию: приём и отправка сообщений, локальное хранение, отображение имён контактов, уведомления со скрытием текста на экране блокировки, вибрация. |
| **PharosCalendar** | `READ_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Локальное чтение событий календаря и дней рождения из контактов, уведомления и точные напоминания, восстановление расписания после перезагрузки. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED` | Тактильный отклик, опциональная запись голосовых заметок локально на устройстве, локальные напоминания по заметкам и восстановление расписания после перезагрузки. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Будильники, таймеры, воспроизведение сигнала будильника в foreground-сервисе, полноэкранное окно срабатывания, восстановление расписания после перезагрузки. |
| **PharosFiles** | `VIBRATE`, опциональное `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` (`<= API 32`), `WRITE_EXTERNAL_STORAGE` (`<= API 29`), `USE_BIOMETRIC`, `USE_FINGERPRINT` (`<= API 28`) | Локальный файловый менеджер (опциональный доступ ко всем файлам с резервным режимом Android SAF, поддержка SD/OTG), биометрическая разблокировка живых сейфов `PHRK02` и тактильный отклик. |

### 7. Внешняя ссылка поддержки

Единственная внешняя ссылка поддержки в приложениях — `https://app.lava.top/pharosteam`. Она открывается в системном браузере только после явного нажатия пользователя. Контакты, идентификаторы и данные приложения в переход не передаются.

### 8. Запрет системных резервных копий, удаление и экспорт

- Во всех восьми приложениях установлены `android:allowBackup="false"` (`8/8`), `android:usesCleartextTraffic="false"` (`8/8`, с `network_security_config.xml`, доверяющим только системным CA), `android:dataExtractionRules="@xml/data_extraction_rules"` и `android:fullBackupContent="@xml/backup_rules"`. Домены `root`, `database`, `sharedpref`, `file` и `external` исключены из `<cloud-backup>` и `<device-transfer>`. При включённой защите экрана `PharosPrivacyShield` (`FLAG_SECURE`) применяется как к основным окнам, так и к чувствительным диалогам и шторкам во всех 8 приложениях.
- Временные файлы экспорта в `cacheDir/shared/` и копии MMS-вложений для передачи в Arca в `cacheDir/mms_handoff/` автоматически удаляются через **5 минут** (`SafFileHelper.cleanupSharedCache` и `SmsRepository`); потоковое шифрование (`VaultFileManager`) использует только приватный каталог `stagingDir` приложения. Чувствительные копирования в буфер обмена (контакты, SMS) помечаются `EXTRA_IS_SENSITIVE = true`. В `src/main` всех 13 модулей **`0`** вызовов `Log.[vdiwe]`.
- Удаление приложения удаляет его локальную базу данных, настройки и сохранённые учётные данные синхронизации (если использовалась редакция `standard`).
- Файлы, экспортированные пользователем через Android SAF (резервные копии `.phvault`, файлы vCard, `.ics` и т. п.), остаются под контролем пользователя и не удаляются автоматически при удалении приложения.

---

## English version

### 1. Core principles

Pharos Suite applications follow data minimization and local-first processing. In both editions (`offline` and `standard`) across all eight apps (including `PharosSuite`):

- zero telemetry, zero analytics, zero trackers, and zero advertising IDs;
- zero ads and zero crash-reporting SDKs;
- no Firebase and no Google Play Services;
- the maintainers operate no data-collection servers and have no access to your contacts, calls, messages, calendar events, notes, alarms, or files.

### 2. Build editions: `offline` vs `standard`

1. **`offline`**
   - Merged manifests across all seven apps declare zero `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_EXACT_ALARM` permissions (**`0` active network permissions**). Optional `MANAGE_EXTERNAL_STORAGE` is declared **strictly in `PharosFiles` only** for full local file management and live directory vaults, is not required to run (Android SAF fallback remains available), and is absent from the other 7 apps.
   - The apps cannot establish network connections.
   - Remote protocol libraries in `PharosFiles` (`jsch`, `smbj`, `bcprov`) are omitted completely from `offline` builds.
   - Update checking is disabled at build and runtime in `offline`.
   - All working data, preferences, logs, and encrypted backups remain strictly on the device.
   - Exact alarms and reminders (`PharosClock`, `PharosCalendar`, `PharosNotes`) use user-controllable `SCHEDULE_EXACT_ALARM` instead of `USE_EXACT_ALARM`.

2. **`standard`**
   - Adds only `INTERNET` and `ACCESS_NETWORK_STATE`.
   - Network access is used solely for user-initiated or user-enabled actions: opt-in E2EE cloud sync, connections to user-configured servers in `PharosFiles`, and opt-in GitHub Releases update checks.
   - Cloud sync and remote connections are disabled by default.
   - A local **Network Audit Log** records outbound sync and update-check requests (timestamp, HTTP method, host, sanitized path with query parameters and fragments stripped, request/response byte counts, HTTP status code, duration, provider type, blocked flag, and a brief error note). `Authorization` headers, cookies, tokens, OAuth codes, passwords, and payload contents are never logged.

### 3. App-specific privacy behavior

- **`PharosMessages`**: stores and processes SMS/MMS strictly locally on the device (with an explicit `ROLE_SMS` exclusivity notice), watches incoming SMS live via `ContentObserver`, resolves local contact names, and deduplicates `+7` / `8` threads on-device. OTP extraction, spam rules, and quarantine run locally with zero external lookups. Notification previews are redacted on the lock screen. The built-in offline link inspector parses URLs locally and performs no automatic HTTP fetches or link previews. **Arca-only safe MMS attachment opening is ON by default**: preflight `org.arca.viewer` signature verification runs before staging attachments in `cacheDir/mms_handoff/` (`32 MiB` cap, 5-minute auto-wipe), and files are handed off to Arca (Safe Rust parsers + ephemeral zero-import Wasm sandbox + Android `isolatedProcess`, 0 permissions, offline-only) with no untrusted decoding in the main process. **Arca must be installed** (via `PharosSuite` or GitHub Releases) when this mode is enabled, and an **Arca verification banner** is shown in the inbox if Arca is missing or unofficially signed. Disabling Arca-only mode routes attachments to the optional `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `exported="false"`, zero network, zero persistent writes) for basic magic-byte/script/macro/MIME/bidi inspection, safe EXIF-stripped PNG re-encoding (`<= 768 px / 512 KiB`), and blocking of dangerous or unsupported Office/PDF/ZIP files; the fallback does not claim immunity to OS kernel bugs.
- **`PharosFiles`**: provides a Recents hub with categories, 30-day Trash bin, cancellable transfer queue, and optional all-files access (`MANAGE_EXTERNAL_STORAGE` — **strictly in `PharosFiles` only**, with Android SAF fallback and SD/OTG volume support). In `offline`, it operates purely locally with zero networking dependencies. **Cryptomator-style live encrypted directory vaults** (`PHRK02`, biometric unlock, auto-lock) can be opted in to Android's system file picker via `PharosVaultDocumentsProvider` (`MANAGE_DOCUMENTS`): locked vaults expose zero filenames or metadata, and unlocked file reads/writes stream through `ParcelFileDescriptor.createReliablePipe` with zero plaintext temporary files written to disk. **Arca-only safe opening** (`org.arca.viewer`, pinned signature check) is ON by default for documents and attachments, with warnings when Arca is missing or unofficially signed. Encrypted `.phvault` archives and `PHRK02` vaults let you choose `AES-256-GCM` (`PHAR02` / `PHRK02`), **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`PHAR03` / `PHRK02`, CTR + Encrypt-then-MAC `HMAC-SHA256`, RFC 7801), or **Cascade `AES-256-GCM + Кузнечик`** (`PHAR03` / `PHRK02`, independent HKDF-SHA256 keys). In `standard`, SFTP, FTPS, FTP, WebDAV, and SMB connect only to user-configured endpoints: FTPS enforces `TLSv1.3`/`TLSv1.2`, `HTTPS` hostname verification, `PBSZ 0` / `PROT P` strictly before `USER`/`PASS`, and CRLF/NUL command-injection guards; credentials are stored solely in `AndroidKeyStore`, never pre-filled in edit UI, and redacted via `redactSensitiveUrlAndText`; explicit amber warnings appear for plaintext FTP and signing-only SMB (SMB3 encryption disabled); SFTP supports SSH keys with TOFU (Trust On First Use) host key verification.
- **`PharosDialer`**: optional 3-tier call recording is off by default and runs only after explicit user opt-in, runtime permissions, and acknowledgement of an unbypassable legal consent notice (covering atomic auto-recording rule toggles, manual recording, and the 10-second diagnostic probe). Recordings are stored locally in encrypted `PHAR02` / `PHRK01` containers (key wrapped via `AndroidKeyStore`) and are never uploaded. Recording without consent or notice may be illegal depending on local laws and proceeds strictly at your own risk and responsibility.
- **`PharosNotes`**: local Easy Notes-style notes (quick creation, interactive card checklists, paper styles, built-in local reminders, and home widgets) and inline voice memos (48-bar interactive waveform scrubber, `1× / 1.5× / 2×` speed, live amplitude capture) are stored strictly on-device. Locked (encrypted) notes scrub plaintext content and tags in domain models (`NotesRepository`), and audio playback and attachment access are guarded on locked notes. Non-voice file attachments default to **Arca-only safe opening** (`org.arca.viewer`, pinned signature check). An unbypassable legal consent notice warns before recording that capturing voice without consent or notice may violate local laws and proceeds strictly at your own risk and responsibility.

### 4. End-to-end encrypted cloud sync (`standard` only)

Before upload, data is encrypted on the device into the streaming **`PHAR02`** container (`AES-256-GCM`, `PBKDF2-HMAC-SHA256` with 600,000 iterations, random salt and base nonce, per-chunk AEAD authentication). Cloud providers receive ciphertext only:

- **Google Drive** — isolated `appDataFolder` via OAuth 2.0 with PKCE (self-built APKs without `PHAROS_GDRIVE_CLIENT_ID` can use Android SAF folder mode).
- **Yandex Disk** — isolated `app:/` sandbox via OAuth 2.0 with PKCE, or WebDAV (`https://webdav.yandex.ru/`).
- **Nextcloud / WebDAV** — user-supplied server URL over HTTPS/TLS (includes presets for ownCloud, Koofr, Hetzner Storage Box, and custom HTTPS WebDAV).
- **Proton Drive** — local Android Storage Access Framework (SAF) bridge through the official Proton Drive app; no direct API calls to Proton servers are performed.

### 5. Update checker & `PharosSuite` hub (`standard` only)

The `standard` edition of each of the 7 core apps includes an opt-in check against the public GitHub Releases API (`api.github.com` over HTTPS with redirects disabled). The default interval is **7 days**, configurable up to **30 days**, manual-only, or disabled. Requests carry no authentication, no device identifiers, no cookies, and no PII. Built-in update checking does not run in the `offline` edition.

The optional **`PharosSuite`** companion app (`standard` only) checks for and installs verified updates for all 7 core apps, **including `offline` editions**, without ever granting `INTERNET` to an `offline` app. The catalog also includes the standalone offline viewer **`Arca`** (`team-ph4r0s/arca`, `org.arca.viewer`, 0 permissions, offline-only, deep link `pharos-suite://app/arca`), verified via `.apk.sha256` checksum and its **separate pinned signing certificate** (`3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`).

- **`PharosSuite` permissions:** `app-suite/src/main/AndroidManifest.xml` declares zero permissions. `app-suite/src/standard/AndroidManifest.xml` declares only `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, and `POST_NOTIFICATIONS`.
- **GitHub host allowlist (HTTPS only, `usesCleartextTraffic="false"`):**
  - `api.github.com` — public release metadata and recent release list;
  - `github.com` — initial release asset path only (`/team-ph4r0s/<repo>/releases/download/<tag>/<file>` with no query, fragment, or userinfo);
  - `objects.githubusercontent.com` — GitHub release asset CDN redirect host;
  - `release-assets.githubusercontent.com` — GitHub release asset CDN redirect host.
- **Zero cookies, zero PII:** requests send no authentication headers, tokens, cookies, device identifiers, or personal data. Only static `User-Agent` headers are used (`PharosUpdater/1.0` for API checks, `PharosSuite/2.1` for asset downloads).
- **Local `NetworkAuditLogger`:** every API check (`UPDATE_CHECK`) and checksum/APK download hop (`SUITE_UPDATER`) is logged locally (timestamp, `GET` method, host, sanitized path without query parameters or fragments, response byte count, HTTP status code, duration, blocked flag, and brief error note). `Authorization` headers, cookies, tokens, and payloads are never logged.
- **Local cache & temporary files:** sanitized public release metadata is cached in `release_cache.json` (`512 KiB` cap). Downloaded APKs undergo SHA-256 and pinned signing certificate verification (plus an explicit check that `offline` APKs do not declare `INTERNET`) and are deleted from `pharos_downloads` upon install completion, cancellation, or error.

### 6. Per-app permissions (`src/main/AndroidManifest.xml`)

The table below lists base manifest permissions (the `offline` edition). The `standard` edition of the 7 core apps adds only `INTERNET` and `ACCESS_NETWORK_STATE`. Base manifests across all eight apps declare zero `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_EXACT_ALARM`; optional `MANAGE_EXTERNAL_STORAGE` is declared strictly in `PharosFiles` only (with Android SAF fallback).

| App | Android permissions | Purpose |
| --- | --- | --- |
| **PharosSuite** *(`standard` only)* | Base manifest: none. `standard`: `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `POST_NOTIFICATIONS` | Optional hub and verified updater: HTTPS requests to allowlisted GitHub hosts, network state checks, handing verified APKs to `PackageInstaller.Session`, and optional update notifications. |
| **PharosContacts** | `READ_CONTACTS`, `WRITE_CONTACTS`, `READ_CALENDAR`, `WRITE_CALENDAR`, `VIBRATE` | Local contact management, reading/writing related calendar dates (such as birthdays), and haptic feedback. |
| **PharosDialer** | `READ_CONTACTS`, `CALL_PHONE`, `READ_CALL_LOG`, `WRITE_CALL_LOG`, `MANAGE_OWN_CALLS`, `READ_PHONE_STATE`, `READ_PHONE_NUMBERS`, `ANSWER_PHONE_CALLS`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_PHONE_CALL`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE` | Default dialer role: placing/answering calls, call history, caller name lookup, call screening, audio/Bluetooth routing, call UI, notifications, and optional local call recording. |
| **PharosMessages** | `SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE` | Default SMS/MMS role: receiving/sending messages, local storage, contact name lookup, lock-screen-redacted notifications, and haptics. |
| **PharosCalendar** | `READ_CALENDAR`, `READ_CONTACTS`, `POST_NOTIFICATIONS`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `SCHEDULE_EXACT_ALARM` | Local calendar event reading, reading contact birthdays, notifications and exact reminders, and rescheduling after reboot. |
| **PharosNotes** | `VIBRATE`, `RECORD_AUDIO`, `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED` | Haptic feedback, optional local voice memos stored on the device, local note reminders, and rescheduling after reboot. |
| **PharosClock** | `POST_NOTIFICATIONS`, `SCHEDULE_EXACT_ALARM`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` | Alarms, timers, foreground media-playback alarm ringing, full-screen alert UI, waking the device, and rescheduling after reboot. |
| **PharosFiles** | `VIBRATE`, optional `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE` (`<= API 32`), `WRITE_EXTERNAL_STORAGE` (`<= API 29`), `USE_BIOMETRIC`, `USE_FINGERPRINT` (`<= API 28`) | Local file browsing/management (optional all-files access with Android SAF fallback, SD/OTG volumes), biometric unlock for live `PHRK02` directory vaults, and haptic feedback. |

### 7. External support link

The sole external support link is `https://app.lava.top/pharosteam`. It opens in your system browser only after an explicit tap. No contacts, identifiers, or application data are attached.

### 8. Backup exclusions, uninstallation & export ownership

- All eight apps declare `android:allowBackup="false"` (`8/8`), `android:usesCleartextTraffic="false"` (`8/8`, with system-CA-only `network_security_config.xml`), `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`. The `root`, `database`, `sharedpref`, `file`, and `external` domains are excluded from both system `<cloud-backup>` and `<device-transfer>`. When screen protection is enabled, `PharosPrivacyShield` (`FLAG_SECURE`) covers both main windows and sensitive dialogs/sheets across all 8 apps.
- Temporary export files in `cacheDir/shared/` and MMS handoff copies for Arca in `cacheDir/mms_handoff/` are automatically swept after **5 minutes** (`SafFileHelper.cleanupSharedCache` and `SmsRepository`); streaming vault encryption (`VaultFileManager`) stages exclusively in an app-private `stagingDir`. Sensitive clipboard copies (contacts and messages) set `EXTRA_IS_SENSITIVE = true`. Production `src/main` code across all 13 modules contains **`0`** `Log.[vdiwe]` calls.
- Uninstalling an app deletes its private database, preferences, and any stored sync credentials (`standard` edition).
- Files exported through Android SAF (such as `.phvault` backups, vCard files, and `.ics` exports) remain under your control and are not deleted when an app is uninstalled.
