# Издания Pharos Suite: Standard и Offline / Pharos Suite Editions: Standard vs Offline

Каждое из 7 основных приложений Pharos Suite v2.2.0 (`versionCode 4`, `versionName 2.2.0` — `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`) собирается в двух вариантах: `standard` и `offline`. Обе сборки работают локально по умолчанию и используют один и тот же код ядра. Дополнительно пакет включает опциональный хаб и центр обновлений **`PharosSuite`** (`:app-suite`), который поставляется только в варианте `standard` (итого **15 APK**: 8 `standard` + 7 `offline`).

Each of the 7 core Pharos Suite v2.2.0 (`versionCode 4`, `versionName 2.2.0`) apps (`PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`) ships in two editions: `standard` and `offline`. Both run locally by default and share the same core codebase. The suite also includes the optional **`PharosSuite`** hub and verified updater app (`:app-suite`), which ships in `standard` only (**15 APKs** total: 8 `standard` + 7 `offline`).

- [Русская версия](#русская-версия)
- [English version](#english-version)
- [Лицензия и атрибуция / License & Attribution](#лицензия-и-атрибуция--license--attribution)

---

<a id="русская-версия"></a>

## Русская версия

### Сравнение Standard и Offline

| Параметр | `standard` | `offline` |
| --- | --- | --- |
| Охватываемые приложения (7) | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles |
| Разрешения в манифесте | Добавляет `INTERNET` и `ACCESS_NETWORK_STATE` только для добровольной синхронизации, удалённых протоколов и проверки обновлений. Без `USE_EXACT_ALARM` во всех приложениях; опциональное `MANAGE_EXTERNAL_STORAGE` объявлено строго только в `PharosFiles` (резервный режим — Android SAF). | `0` активных сетевых разрешений (без `INTERNET` и `ACCESS_NETWORK_STATE`), без `USE_EXACT_ALARM` во всех 7 приложениях; опциональное `MANAGE_EXTERNAL_STORAGE` объявлено строго только в `PharosFiles` (резервный режим — Android SAF). |
| Облачная E2EE-синхронизация | По желанию пользователя (выключена по умолчанию): Google Drive (`appDataFolder`, OAuth 2.0 PKCE), Яндекс Диск (`app:/` или WebDAV), Nextcloud/WebDAV (обязательный TLS). | Отсутствует. |
| Локальный экспорт, сейфы и Proton Drive | Поддерживаются: локальный экспорт/импорт `.phvault`, живые директории-сейфы `PHRK02` и `DocumentsProvider` в `PharosFiles`, а также Proton Drive через системный Android SAF bridge. | Поддерживаются: локальный экспорт/импорт `.phvault`, живые директории-сейфы `PHRK02` и `DocumentsProvider` в `PharosFiles`, а также Proton Drive через системный Android SAF bridge. |
| Удалённые протоколы в PharosFiles | SFTP, FTPS, FTP, WebDAV, SMB (с поддержкой SSH-ключей и проверкой хоста TOFU). | Полностью исключены вместе с сетевыми библиотеками (`jsch`, `smbj`, `bcprov`). |
| Проверка обновлений GitHub Releases | По желанию пользователя: по умолчанию раз в 7 дней, настраивается до 30 дней, доступна ручная проверка или полное отключение. Персональные данные не отправляются — выполняется только HTTPS `GET` к API GitHub Releases конкретного приложения. | Отсутствует внутри приложения; обновления можно устанавливать через опциональный `PharosSuite` или вручную с GitHub Releases. |
| Телеметрия, реклама и сторонние SDK | Отсутствуют: нет телеметрии, рекламы, аналитики, crash reporting SDK, Firebase и Google Play Services. | Отсутствуют: нет телеметрии, рекламы, аналитики, crash reporting SDK, Firebase и Google Play Services. |
| Каналы распространения | Прямые релизы на GitHub. | Рекомендуется для F-Droid, IzzyOnDroid и изолированных (air-gapped) устройств. |

### Какую сборку выбрать

- **F-Droid, IzzyOnDroid и air-gapped устройства:** выбирайте `offline` — в манифесте физически нет сетевых разрешений, поэтому система не позволит приложению выйти в сеть.
- **Локальная работа и ручные резервные копии:** выбирайте `offline`, если достаточно локального экспорта/импорта `.phvault` или переноса файлов через Proton Drive (Android SAF bridge).
- **Облачная синхронизация и удалённые серверы:** выбирайте `standard`, если нужна добровольная E2EE-синхронизация (Google Drive, Яндекс Диск, Nextcloud/WebDAV) или доступ к SFTP, FTPS, FTP, WebDAV и SMB в `PharosFiles`.
- **Уведомления о новых версиях:** выбирайте `standard`, если хотите использовать добровольную проверку обновлений через GitHub Releases API (её можно отключить в любой момент).

### PharosSuite (только `standard`) и обновление Offline-редакций

**`PharosSuite`** (`:app-suite`, `team.pharos.suite`) — опциональное приложение-компаньон для установки, проверки версий и обновления всех приложений пакета из официальных релизов GitHub. Оно собирается **только** в варианте `standard` (варианта `offline` для самого хаба нет, так как его основная задача — загрузка релизов и контрольных сумм с GitHub).

- **Изоляция разрешений:** базовый манифест `app-suite/src/main/AndroidManifest.xml` **не содержит ни одного разрешения** (в том числе нет `INTERNET`). Разрешения добавляются только в `app-suite/src/standard/AndroidManifest.xml`:
  - `INTERNET` — HTTPS-запросы к публичному GitHub Releases API и скачивание `SHA256SUMS.txt` и APK с allowlist-хостов GitHub;
  - `ACCESS_NETWORK_STATE` — проверка наличия сети перед запуском фоновой проверки обновлений;
  - `REQUEST_INSTALL_PACKAGES` — передача проверенных APK в системный установщик Android (`PackageInstaller.Session`);
  - `POST_NOTIFICATIONS` — опциональные уведомления о доступных обновлениях.
- **Только TLS:** в манифесте установлено `android:usesCleartextTraffic="false"`, а `network_security_config.xml` запрещает открытый HTTP и доверяет только системным корневым сертификатам.
- **Как `offline`-приложения обновляются без `INTERNET`:** скачивание и криптографическая проверка выполняются исключительно внутри `PharosSuite`. Перед запуском системной установки `ApkIntegrityVerifier` проверяет:
  1. совпадение SHA-256 файла с подписанным `SHA256SUMS.txt` (константное время через `MessageDigest.isEqual`);
  2. точное совпадение `packageName`;
  3. наличие ровно одного подписанта и совпадение SHA-256 его сертификата с закреплённым отпечатком `OFFICIAL_CERT_SHA256` (мультиподпись отклоняется);
  4. отсутствие даунгрейда (`archiveVersionCode >= installedVersionCode`);
  5. для `AppEdition.OFFLINE` — **явное отсутствие `android.permission.INTERNET` и `android.permission.ACCESS_NETWORK_STATE`** в списке `requestedPermissions` архива (`OFFLINE_HAS_INTERNET`).
  Таким образом, установленное `offline`-приложение получает обновления через `PharosSuite`, **никогда не получая разрешения `INTERNET`**.
- **Независимость загрузок:** установка `PharosSuite` полностью добровольна; прямые загрузки `Standard` и `Offline` APK со страниц GitHub Releases каждого приложения всегда остаются доступными.

### Проверка контрольных сумм и подписи APK

Перед установкой или обновлением APK проверьте его контрольную сумму SHA-256 и подпись разработчика.

1. Проверка контрольных сумм из файла релиза `SHA256SUMS.txt`:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Проверка подписи конкретного APK с помощью `apksigner` (из Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Ожидаемый отпечаток SHA-256 публичного сертификата подписи релиза:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

Все 15 APK (8 `standard` + 7 `offline`) из монорепозитория и отдельных репозиториев приложений подписаны одним и тем же ключом. Этот же SHA-256-отпечаток закреплён в `PharosSuite` (`OFFICIAL_CERT_SHA256`) для проверки обновлений перед установкой.

---

<a id="english-version"></a>

## English version

### Standard vs Offline comparison

| Aspect | `standard` | `offline` |
| --- | --- | --- |
| Apps covered (7) | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles |
| Manifest permissions | Adds `INTERNET` and `ACCESS_NETWORK_STATE` only for opt-in sync, remote protocols, and update checks. Zero `USE_EXACT_ALARM` across all apps; optional `MANAGE_EXTERNAL_STORAGE` is declared strictly in `PharosFiles` only (Android SAF fallback). | `0` active network permissions (zero `INTERNET`, zero `ACCESS_NETWORK_STATE`), zero `USE_EXACT_ALARM` across all 7 apps; optional `MANAGE_EXTERNAL_STORAGE` is declared strictly in `PharosFiles` only (Android SAF fallback). |
| Cloud E2EE sync | Opt-in (disabled by default): Google Drive (`appDataFolder`, OAuth 2.0 PKCE), Yandex Disk (`app:/` or WebDAV), Nextcloud/WebDAV (TLS required). | Not included. |
| Local export, vaults & Proton Drive | Supported: local `.phvault` export/import, live `PHRK02` directory vaults and `DocumentsProvider` in `PharosFiles`, and Proton Drive via Android SAF bridge. | Supported: local `.phvault` export/import, live `PHRK02` directory vaults and `DocumentsProvider` in `PharosFiles`, and Proton Drive via Android SAF bridge. |
| PharosFiles remote protocols | SFTP, FTPS, FTP, WebDAV, SMB (with SSH keys and TOFU host verification). | Completely omitted along with remote network libraries (`jsch`, `smbj`, `bcprov`). |
| GitHub Releases update checker | Opt-in: defaults to every 7 days, configurable up to 30 days, manual check, or completely disabled. Sends zero PII (only an HTTPS `GET` to the app's GitHub Releases API endpoint). | Not included inside the app; updates can still be installed via the optional `PharosSuite` app or manually from GitHub Releases. |
| Telemetry, ads & third-party SDKs | None: zero telemetry, zero ads, zero analytics, zero crash reporting SDKs, zero Firebase, zero Google Play Services. | None: zero telemetry, zero ads, zero analytics, zero crash reporting SDKs, zero Firebase, zero Google Play Services. |
| Distribution | Direct GitHub releases. | Recommended for F-Droid, IzzyOnDroid, and air-gapped devices. |

### Which edition to choose

- **F-Droid, IzzyOnDroid, and air-gapped devices:** pick `offline` — the manifest declares no network permissions, so the OS enforces offline operation.
- **Local-only workflows and manual backups:** pick `offline` if local `.phvault` export/import and Proton Drive via the Android SAF bridge cover your needs.
- **Cloud sync and remote file servers:** pick `standard` if you want opt-in E2EE cloud sync (Google Drive, Yandex Disk, Nextcloud/WebDAV) or SFTP, FTPS, FTP, WebDAV, and SMB access in `PharosFiles`.
- **Release update checks:** pick `standard` if you want the opt-in GitHub Releases update checker (can be set to manual or turned off completely).

### PharosSuite (`standard` only) and updating Offline editions

**`PharosSuite`** (`:app-suite`, `team.pharos.suite`) is an optional companion app for installing, inspecting, and updating Pharos Suite apps from official GitHub releases. It ships in **`standard` only** (there is no `offline` edition of the hub because its purpose is fetching releases and checksums from GitHub).

- **Manifest isolation:** `app-suite/src/main/AndroidManifest.xml` declares **zero permissions** (no `INTERNET`). Permissions are declared solely in `app-suite/src/standard/AndroidManifest.xml`:
  - `INTERNET` — HTTPS requests to the public GitHub Releases API and downloading `SHA256SUMS.txt` and APKs from allowlisted GitHub hosts;
  - `ACCESS_NETWORK_STATE` — checking connectivity before scheduled background update checks;
  - `REQUEST_INSTALL_PACKAGES` — handing verified APKs to Android's `PackageInstaller.Session`;
  - `POST_NOTIFICATIONS` — optional notifications when new releases are available.
- **TLS only:** `android:usesCleartextTraffic="false"` and `network_security_config.xml` block cleartext HTTP and trust system CAs only.
- **How `offline` apps update without ever gaining `INTERNET`:** all downloading and cryptographic checks run strictly inside `PharosSuite`. Before calling the Android installer, `ApkIntegrityVerifier` enforces:
  1. constant-time SHA-256 verification against the release's `SHA256SUMS.txt` (`MessageDigest.isEqual`);
  2. exact `packageName` match;
  3. single-signer requirement and constant-time match against the pinned `OFFICIAL_CERT_SHA256` fingerprint (multi-signer APKs are rejected);
  4. non-downgrade enforcement (`archiveVersionCode >= installedVersionCode`);
  5. for `AppEdition.OFFLINE`, **explicit verification that `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are absent** from `requestedPermissions` (`OFFLINE_HAS_INTERNET`).
  Installed `offline` apps receive verified updates through `PharosSuite` without ever declaring or gaining `INTERNET`.
- **Standalone downloads remain available:** `PharosSuite` is strictly optional; direct `Standard` and `Offline` APK downloads from each app's GitHub Releases always remain supported.

### APK checksum and signature verification

Verify both the SHA-256 checksum and the signing certificate before installing or upgrading an APK.

1. Verify checksums against `SHA256SUMS.txt` from the release page:

```bash
sha256sum -c SHA256SUMS.txt
```

2. Verify the APK signature using `apksigner` (from Android SDK Build-Tools):

```bash
apksigner verify --print-certs <apk>
```

Expected public release signing certificate SHA-256 fingerprint:

```text
C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED
```

All 15 APKs (8 `standard` + 7 `offline`) across the monorepo and standalone app repositories are signed with the same key. The same SHA-256 fingerprint is pinned inside `PharosSuite` (`OFFICIAL_CERT_SHA256`) to verify updates before installation.

---

<a id="лицензия-и-атрибуция--license--attribution"></a>

## Лицензия и атрибуция / License & Attribution

- **Лицензия / License:** `GPL-3.0-or-later` (дополнительные условия / Additional Terms: §7(b))
- **Репозиторий / Repository:** <https://github.com/team-ph4r0s/PharosSuite>
- **Авторы / Maintainers:** Pharos Team — `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (аккаунты организации / org accounts: `@team-ph4r0s`, `@ph4r0s-team`)
- **Добровольная поддержка / Voluntary support:** <https://app.lava.top/pharosteam>
