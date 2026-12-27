# Pharos Suite v2.1.0

Release date: 2026-12-27 | `versionCode 3` · `versionName 2.1.0` | `minSdk 26` · `targetSdk 36` · `compileSdk 36` | License: GPL-3.0-or-later (§7(b))

[Русская версия](#русская-версия) · [English version](#english-version)

---

<a id="русская-версия"></a>

## Русская версия

Релиз **Pharos Suite v2.1.0** расширяет монорепозиторий [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) до **13 Gradle-модулей**: **8 Android-приложений** и **5 общих библиотек ядра**. Собираются **15 подписанных релизных R8 APK** (8 `standard` + 7 `offline`). Во всех модулях нет телеметрии, аналитики, рекламы, crash-репортеров, Firebase и Google Play Services.

### Состав пакета (8 приложений, `versionCode 3`, `versionName 2.1.0`)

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

### Основные изменения v2.1.0

- **Новое приложение — PharosSuite (`:app-suite`):** необязательный хаб для просмотра каталога, установленной редакции (`standard` / `offline`), журнала изменений и установки проверенных релизов с GitHub. Позволяет обновлять `offline`-приложения без выдачи им разрешения `INTERNET`. Ручная загрузка APK из релизов GitHub по-прежнему полностью поддерживается.
- **Конвейер проверки APK (`:app-suite`):**
  - `SuiteDownloadClient`: только HTTPS `GET` с отключёнными авторедиректами (`MAX_REDIRECT_HOPS = 3`), начальный URL ограничен `/team-ph4r0s/<repo>/releases/download/<tag>/<file>` на `github.com`, перенаправления разрешены только на `github.com`, `objects.githubusercontent.com` и `release-assets.githubusercontent.com`, лимиты размера (`64 КиБ` для `SHA256SUMS.txt`, `64 МиБ` для APK), запись в `NetworkAuditLogger` (`SUITE_UPDATER`).
  - `Sha256SumsParser` и `ApkIntegrityVerifier`: строгий UTF-8 (`CodingErrorAction.REPORT`), сравнение SHA-256 за постоянное время (`MessageDigest.isEqual`), проверка единственного сертификата подписи по закреплённому отпечатку `OFFICIAL_CERT_SHA256`, совпадение `packageName`, защита от отката `versionCode` и явный отказ при наличии `android.permission.INTERNET` в `offline`-сборке (`OFFLINE_HAS_INTERNET`).
  - `SuitePackageInstaller` и неэкспортируемый `SuiteInstallResultReceiver`: привязка сессии `PackageInstaller` к 128-битному одноразовому значению `SecureRandom` (сравнение через `MessageDigest.isEqual`) и удаление временных APK после завершения, отмены или ошибки.
- **Выбор шифра для зашифрованных архивов `PharosFiles` (`PHAR02` / `PHAR03`):**
  - `AES-256-GCM` (`PHAR02`, полная совместимость с `v2.0.0`);
  - **ГОСТ Р 34.12-2015 «Кузнечик» (Kuznyechik)** (`PHAR03`, режим CTR + Encrypt-then-MAC `HMAC-SHA256`, проверен по тестовым векторам **RFC 7801 Section 5**);
  - **Каскад `AES-256-GCM + Кузнечик`** (`PHAR03`, независимые ключи HKDF-SHA256 на каждый слой, проверка внутреннего MAC до расшифровки CTR).
- **Встроенные голосовые заметки в `PharosNotes`:** интерактивная шкала из **48 столбцов** (перемотка касанием и перетаскиванием), скорость воспроизведения **`1× / 1.5× / 2×`**, захват амплитуды в реальном времени при записи (`AmplitudeCaptureBuffer`) и блокировка воспроизведения/доступа к аудиовложениям для зашифрованных (locked) заметок.
- **Явное юридическое уведомление о записи (`PharosDialer`, `PharosNotes`):** необходимое подтверждение перед включением правил автозаписи (атомарное обновление флага согласия и режима), ручной записи, **10-секундной диагностики** в `PharosDialer` и записи голосовых заметок в `PharosNotes`. Указывается, что запись без согласия или уведомления собеседников может нарушать местные законы и выполняется исключительно на риск и под ответственность пользователя.
- **Интеграция просмотрщика Arca (Wave 9–10, `team-ph4r0s/arca`, `org.arca.viewer`):**
  - Отдельная карточка в каталоге `PharosSuite` (0 разрешений, только офлайн, проверка контрольной суммы `.apk.sha256`, отдельный закреплённый сертификат подписи SHA-256, прямая ссылка `pharos-suite://app/arca`).
  - Изоляция в Arca: безопасные парсеры на Rust, эфемерная Wasm-песочница без импортов и Android `isolatedProcess` (Wall 0).
  - **Режим «только Arca» включён по умолчанию** в **`PharosMessages`** (все MMS-вложения через `cacheDir/mms_handoff/` с автоочисткой через 5 минут и лимитом 32 МиБ, без декодирования в основном процессе; добавлено уведомление об исключительности роли `ROLE_SMS`), **`PharosFiles`** и **`PharosNotes`** (для неголосовых файловых вложений; голосовые заметки остаются встроенными). Когда режим включён, **Arca необходимо установить** (через `PharosSuite` или GitHub Releases); при обнаружении неофициальной подписи выводится предупреждение.
  - **Опциональный резервный режим в `PharosMessages`:** при отключении «только Arca» вложения направляются в `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `exported="false"`, без сети и постоянной записи) для базовой проверки сигнатур, скриптов/макросов, MIME/расширений и bidi-подмены, перекодирования безопасных изображений в PNG без EXIF (`<= 768 px / 512 КиБ`) и блокировки опасных или неподдерживаемых Office/PDF/ZIP. Ни резервный режим, ни сама песочница не заявляют неуязвимость к ошибкам ядра ОС.
- **Улучшения интерфейса `PharosSuite`:** в `CatalogScreen` описание карточки увеличено с `2` до `3` строк (`4` при крупном шрифте), чтобы исключить обрезку `...`; в таблице сравнения редакций `SuiteHelpGuideScreen` сокращены подписи строк (`E2EE-синк`, `Копии`) для исключения переносов внутри слов.
- **Компактные имена в лаунчере (`P*`):** на экране приложений отображаются короткие подписи `PSuite`, `PContacts`, `PDialer`, `PMessages`, `PCalendar`, `PNotes`, `PClock`, `PFiles` (`android:label="@string/launcher_name"` на `.MainActivity`), чтобы названия не обрезались; внутри самих приложений сохраняются полные имена `Pharos*`.
- **Обновление версий:** все 8 приложений переведены на `versionCode 3` и `versionName 2.1.0`.

### Усиление безопасности (Wave 4–10)

- **Удалённые подключения и гигиена секретов (`:app-files`, `:core:sync`):** FTPS использует `TLSv1.3`/`TLSv1.2`, проверку имени хоста по схеме `HTTPS` (`endpointIdentificationAlgorithm`) и команды `PBSZ 0` / `PROT P` строго до `USER`/`PASS`; во всех командах FTP блокируются CR, LF, NUL и управляющие символы ISO; адрес `PASV` сверяется с IP управляющего соединения. Секреты хранятся только в `KeystoreKeyManager` (`RemoteConnectionStore`), не подставляются в форму редактирования, очищаются из `CharArray`-буферов и маскируются через централизованную функцию `redactSensitiveUrlAndText`. Для открытого FTP и режима SMB только с подписью (без шифрования SMB3) выводятся явные янтарные предупреждения.
- **Межмодульная изоляция секретов (все 13 модулей / 8 приложений):** во всех 8/8 приложениях включены `allowBackup="false"`, `usesCleartextTraffic="false"` с `network_security_config.xml` (только системные CA) и исключения `<cloud-backup>` + `<device-transfer>` в `data_extraction_rules.xml`; строго ограниченный `FileProvider` настроен в **6/8** приложениях (`:app-messages` открывает исключительно `cacheDir/mms_handoff/` для передачи в Arca; в `:app-clock` и `:app-suite` провайдер отсутствует); внедрена автоочистка `cacheDir/shared/` и `cacheDir/mms_handoff/` каждые **5 минут** (`SafFileHelper.cleanupSharedCache` и `SmsRepository` с проверкой канонического пути и пропуском symlink); `VaultFileManager` использует только приватную директорию `stagingDir` приложения; диалоги отправки прикрепляют `ClipData` с `FLAG_GRANT_READ_URI_PERMISSION`; чувствительные копирования в буфер обмена (`ContactActionsHelper`, `SmsActionReceiver`, `PharosMessagesNav`) помечаются `EXTRA_IS_SENSITIVE = true`; **`0`** вызовов `Log.[vdiwe]` в `src/main` во всех 13 модулях; **13 автоматических блокирующих проверок** в `scripts/audit_zero_ai_and_security.ps1` (включая Check #12 `usesCleartextTraffic="false"` и Check #13: `GuestAttachmentSandboxService` имеет `isolatedProcess="true"` и `exported="false"`).
- **Защита окон и экрана блокировки:** `PharosPrivacyShield` (`:core:design`) обходит полную цепочку `view.parent` для поиска `DialogWindowProvider` (защита вложенных диалогов и листов Compose) и сохраняет состояние `FLAG_SECURE`, установленное вне контроллера. В `AlarmRingingActivity` (`:app-clock`) добавлен `PharosPrivacyShield` по настройке `screenProtectionEnabled`.
- **Защита IPC и глубоких ссылок (`:core:interop`, `:app-dialer`):** `PharosDeepLinkParser` отклоняет и удаляет управляющие символы C0/C1 (`U+0000..U+001F`, `U+007F..U+009F`), метки/переопределения/изоляты двунаправленного текста (`U+061C`, `U+200E..U+200F`, `U+202A..U+202E`, `U+2066..U+2069`), невидимые символы нулевой ширины (`U+200B..U+200D`, `U+FEFF`) и разделители строк/абзацев (`U+2028..U+2029`). Символы MMI/USSD/DTMF (`*`, `#`, `,`, `;`) удаляются из телефонных ссылок `DialNumber`, fallback-вызова `tel:` и входящих `tel:`/`pharos://dialer/dial` в `app-dialer/MainActivity` (длина `sanitizePhoneFilter` ограничена `128` символами). В `PharosInteropRouter` параметры SMS (`openSmsThread`, `composeSms`) очищаются и ограничиваются по длине до перехода к резервному `ACTION_SENDTO` (`smsto:`).
- **Конфиденциальность уведомлений о звонках:** `CallNotificationManager` (`:app-dialer`) переведён на `VISIBILITY_PRIVATE` с обезличенной `publicVersion` для входящих и текущих вызовов.
- **Изоляция манифеста `:app-suite`:** нулевой список разрешений в базовом манифесте; разрешения `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES` и `POST_NOTIFICATIONS` вынесены строго в `src/standard/AndroidManifest.xml`.

### Размеры APK и проверка подлинности

Проверенные размеры подписанных релизных R8 APK (`versionCode 3`, `versionName 2.1.0`): **`offline` (7 APK) — `16.81 MB`**, **`standard` (7 основных APK) — `18.61 MB`**, **`PharosSuite` (1 APK) — `2.52 MB`** (`standard` все 8 APK — `21.13 MB`; итого 15 APK — **`37.94 MB`**).

| Приложение | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosSuite** (`app-suite-standard-release.apk`) | `2.52 MB` | — |
| **PharosContacts** (`app-contacts-*-release.apk`) | `2.59 MB` | `2.58 MB` |
| **PharosDialer** (`app-dialer-*-release.apk`) | `2.48 MB` | `2.47 MB` |
| **PharosMessages** (`app-messages-*-release.apk`) | `2.19 MB` | `2.17 MB` |
| **PharosCalendar** (`app-calendar-*-release.apk`) | `2.58 MB` | `2.58 MB` |
| **PharosNotes** (`app-notes-*-release.apk`) | `2.59 MB` | `2.59 MB` |
| **PharosClock** (`app-clock-*-release.apk`) | `2.30 MB` | `2.30 MB` |
| **PharosFiles** (`app-files-*-release.apk`) | `3.86 MB` | `2.12 MB` |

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

**Pharos Suite v2.1.0** expands the [`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) monorepo to **13 Gradle modules**: **8 Android applications** and **5 shared core libraries**, shipping **15 signed R8 release APKs** (8 `standard` + 7 `offline`). Every module ships with zero telemetry, zero analytics, zero ads, zero crash reporting SDKs, no Firebase, and no Google Play Services.

### Applications (8 apps, `versionCode 3`, `versionName 2.1.0`)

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

### Key changes in v2.1.0

- **New app — PharosSuite (`:app-suite`):** optional hub showing the suite catalog, installed edition (`standard` / `offline`), changelogs, and verified GitHub Releases installation. Allows updating `offline` apps without granting `INTERNET` to `offline` builds. Standalone APK downloads from GitHub Releases remain fully supported.
- **Verified download & install pipeline (`:app-suite`):**
  - `SuiteDownloadClient`: HTTPS-only `GET` with `instanceFollowRedirects = false` (`MAX_REDIRECT_HOPS = 3`), initial URL restricted to `/team-ph4r0s/<repo>/releases/download/<tag>/<file>` on `github.com`, redirects restricted to `github.com`, `objects.githubusercontent.com`, and `release-assets.githubusercontent.com`, bounded sizes (`64 KiB` for `SHA256SUMS.txt`, `64 MiB` for APKs), and `SUITE_UPDATER` entries in `NetworkAuditLogger`.
  - `Sha256SumsParser` & `ApkIntegrityVerifier`: strict UTF-8 decoding (`CodingErrorAction.REPORT`), constant-time SHA-256 verification (`MessageDigest.isEqual`), single-signer pinned certificate matching (`OFFICIAL_CERT_SHA256`), exact `packageName` and non-downgrade `versionCode` checks, and explicit `OFFLINE_HAS_INTERNET` rejection for `offline` APKs.
  - `SuitePackageInstaller` & non-exported `SuiteInstallResultReceiver`: binds each `PackageInstaller` session to a 128-bit `SecureRandom` nonce validated via `MessageDigest.isEqual` and deletes temp APKs on completion, cancellation, or error.
- **Encrypted archive cipher selection in `PharosFiles` (`PHAR02` / `PHAR03`):**
  - `AES-256-GCM` (`PHAR02`, compatible with `v2.0.0`);
  - **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`PHAR03`, CTR mode + Encrypt-then-MAC `HMAC-SHA256`, verified against **RFC 7801 Section 5** test vectors);
  - **Cascade `AES-256-GCM + Кузнечик`** (`PHAR03`, independent HKDF-SHA256 keys per layer, inner MAC verified before inner CTR decryption).
- **Inline voice memos in `PharosNotes`:** **48-bar** interactive waveform scrubber (tap + drag precise seek), **`1× / 1.5× / 2×`** playback speed, live recording amplitude capture (`AmplitudeCaptureBuffer`), and locked-note attachment guards stopping playback/access on locked notes.
- **Unbypassable call & voice recording legal consent disclaimers (`PharosDialer`, `PharosNotes`):** explicit acknowledgement gates auto-recording rules (atomic consent + mode update), manual recording, the **10-second diagnostic probe** in `PharosDialer`, and voice memo recording in `PharosNotes`, stating that recording without consent/notice may be illegal depending on local laws and proceeds strictly at the user's own risk and responsibility.
- **Arca viewer integration (Wave 9–10, `team-ph4r0s/arca`, `org.arca.viewer`):**
  - Dedicated `PharosSuite` catalog entry (0 permissions, offline-only, `.apk.sha256` verification, separate pinned signing certificate SHA-256, 1-tap deep link `pharos-suite://app/arca`).
  - Arca isolates document parsing with Safe Rust parsers, an ephemeral zero-import Wasm sandbox, and Android `isolatedProcess` (Wall 0).
  - **Arca-only safe opening is ON by default** across **`PharosMessages`** (all MMS attachments staged in `cacheDir/mms_handoff/` with 5-minute auto-wipe and 32 MiB cap, zero untrusted decoding in the main process, plus `ROLE_SMS` exclusivity notice), **`PharosFiles`**, and **`PharosNotes`** (non-voice file attachments; voice memos remain inline). **Arca must be installed** (via `PharosSuite` or GitHub Releases) when Arca-only mode is enabled, and an explicit warning appears if an unofficial signature is detected.
  - **Optional fallback in `PharosMessages`:** disabling Arca-only mode routes attachments to `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `exported="false"`, zero network, zero persistent writes) for basic magic-byte/script/macro/MIME/bidi inspection, safe EXIF-stripped PNG re-encode (`<= 768 px / 512 KiB`), and blocking of dangerous or unsupported Office/PDF/ZIP files. Neither the fallback nor the sandbox claims immunity to OS kernel bugs.
- **PharosSuite UI polish:** expanded app card summaries in `CatalogScreen` from `2` to `3` lines (`4` at large font scale) to eliminate ellipsis truncation, and shortened Russian edition-comparison row labels in `SuiteHelpGuideScreen` (`E2EE-синк`, `Копии`) to prevent mid-word wrapping.
- **Compact launcher labels (`P*`):** launcher icons use short labels `PSuite`, `PContacts`, `PDialer`, `PMessages`, `PCalendar`, `PNotes`, `PClock`, and `PFiles` (`android:label="@string/launcher_name"` on `.MainActivity`) so names fit cleanly without truncation, while full `Pharos*` names remain inside every app.
- **Version bump:** updated all 8 applications to `versionCode 3` and `versionName 2.1.0`.

### Security hardening (Wave 4–10)

- **Remote connections & secret hygiene (`:app-files`, `:core:sync`):** FTPS enforces `TLSv1.3`/`TLSv1.2`, `HTTPS` hostname verification (`endpointIdentificationAlgorithm`), and `PBSZ 0` / `PROT P` strictly before `USER`/`PASS`; all FTP verbs/arguments reject CR, LF, NUL, and ISO control characters; `PASV` data endpoints must match the control peer IP. Credentials live solely in `KeystoreKeyManager`-encrypted storage (`RemoteConnectionStore`), are never pre-filled in edit UI, are wiped from `CharArray` buffers after use, and are redacted through centralized `redactSensitiveUrlAndText`. Explicit amber warnings are shown for plaintext FTP and signing-only SMB (SMB3 encryption disabled).
- **Cross-app secret isolation (all 13 modules / 8 apps):** `allowBackup="false"`, `usesCleartextTraffic="false"` with system-CA-only `network_security_config.xml`, and `<cloud-backup>` + `<device-transfer>` exclusions in `data_extraction_rules.xml` across all 8/8 apps; strictly scoped `FileProvider` in **6/8** apps (`:app-messages` exposes solely `cacheDir/mms_handoff/` for Arca handoff; `:app-clock` and `:app-suite` declare none); **5-minute** auto-wipe for `cacheDir/shared/` (`SafFileHelper.cleanupSharedCache`) and `cacheDir/mms_handoff/` (canonical-root containment, symlink skip); `VaultFileManager` requires app-private `stagingDir`; share choosers attach `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION`; `EXTRA_IS_SENSITIVE = true` set on sensitive clipboard copies (`ContactActionsHelper`, `SmsActionReceiver`, `PharosMessagesNav`); **`0`** `Log.[vdiwe]` calls in `src/main` across all 13 modules; **13 automated blocking checks** in `scripts/audit_zero_ai_and_security.ps1` (including Check #12 `usesCleartextTraffic="false"` and Check #13 enforcing `GuestAttachmentSandboxService` has `isolatedProcess="true"` and `exported="false"`).
- **Window & lock-screen protection:** `PharosPrivacyShield` (`:core:design`) walks the full `view.parent` chain to locate `DialogWindowProvider` windows for nested Compose dialogs and sheets, and preserves externally set `FLAG_SECURE` flags on release. `AlarmRingingActivity` (`:app-clock`) applies `PharosPrivacyShield` according to `screenProtectionEnabled`.
- **IPC & deep-link hardening (`:core:interop`, `:app-dialer`):** `PharosDeepLinkParser` rejects and strips C0/C1 ISO controls (`U+0000..U+001F`, `U+007F..U+009F`), Unicode bidi marks/overrides/isolates (`U+061C`, `U+200E..U+200F`, `U+202A..U+202E`, `U+2066..U+2069`), zero-width chars (`U+200B..U+200D`, `U+FEFF`), and line/paragraph separators (`U+2028..U+2029`). MMI/USSD/DTMF characters (`*`, `#`, `,`, `;`) are stripped from `DialNumber` deep links, `tel:` dial fallbacks, and incoming `tel:` / `pharos://dialer/dial` intents in `app-dialer/MainActivity` (`sanitizePhoneFilter` capped at `128` chars). `PharosInteropRouter` sanitizes and bounds SMS parameters (`openSmsThread`, `composeSms`) before both primary dispatch and `ACTION_SENDTO` (`smsto:`) fallback.
- **Call-notification privacy:** `CallNotificationManager` (`:app-dialer`) uses `VISIBILITY_PRIVATE` with redacted `publicVersion` notifications for incoming and ongoing calls.
- **`:app-suite` manifest isolation:** zero permissions in base `src/main/AndroidManifest.xml`; `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, and `POST_NOTIFICATIONS` isolated strictly to `src/standard/AndroidManifest.xml`.

### APK sizes & verification

Verified signed R8 release APK sizes (`versionCode 3`, `versionName 2.1.0`): **`offline` (7 APKs) — `16.81 MB`**, **`standard` (7 core APKs) — `18.61 MB`**, **`PharosSuite` (1 APK) — `2.52 MB`** (all 8 `standard` APKs — `21.13 MB`; grand total 15 APKs — **`37.94 MB`**).

| App | `standard` APK | `offline` APK |
| --- | :---: | :---: |
| **PharosSuite** (`app-suite-standard-release.apk`) | `2.52 MB` | — |
| **PharosContacts** (`app-contacts-*-release.apk`) | `2.59 MB` | `2.58 MB` |
| **PharosDialer** (`app-dialer-*-release.apk`) | `2.48 MB` | `2.47 MB` |
| **PharosMessages** (`app-messages-*-release.apk`) | `2.19 MB` | `2.17 MB` |
| **PharosCalendar** (`app-calendar-*-release.apk`) | `2.58 MB` | `2.58 MB` |
| **PharosNotes** (`app-notes-*-release.apk`) | `2.59 MB` | `2.59 MB` |
| **PharosClock** (`app-clock-*-release.apk`) | `2.30 MB` | `2.30 MB` |
| **PharosFiles** (`app-files-*-release.apk`) | `3.86 MB` | `2.12 MB` |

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
