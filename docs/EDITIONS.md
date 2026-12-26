# Издания Pharos Suite: Standard и Offline / Pharos Suite Editions: Standard vs Offline

Каждое из 7 приложений Pharos Suite v2.0.0 (`PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`) собирается в двух вариантах: `standard` и `offline`. Обе сборки работают локально по умолчанию и используют один и тот же код ядра.

Each of the 7 Pharos Suite v2.0.0 apps (`PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`) ships in two editions: `standard` and `offline`. Both run locally by default and share the same core codebase.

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
| Разрешения в манифесте | Добавляет `INTERNET` и `ACCESS_NETWORK_STATE` только для добровольной синхронизации, удалённых протоколов и проверки обновлений. Без `USE_EXACT_ALARM` и `MANAGE_EXTERNAL_STORAGE`. | Без `INTERNET`, без `ACCESS_NETWORK_STATE`, без `USE_EXACT_ALARM`, без `MANAGE_EXTERNAL_STORAGE`. |
| Облачная E2EE-синхронизация | По желанию пользователя (выключена по умолчанию): Google Drive (`appDataFolder`, OAuth 2.0 PKCE), Яндекс Диск (`app:/` или WebDAV), Nextcloud/WebDAV (обязательный TLS). | Отсутствует. |
| Локальный экспорт и Proton Drive | Поддерживаются: локальный экспорт/импорт `.phvault` и Proton Drive через системный Android SAF bridge. | Поддерживаются: локальный экспорт/импорт `.phvault` и Proton Drive через системный Android SAF bridge. |
| Удалённые протоколы в PharosFiles | SFTP, FTPS, FTP, WebDAV, SMB (с поддержкой SSH-ключей и проверкой хоста TOFU). | Полностью исключены вместе с сетевыми библиотеками (`jsch`, `smbj`, `bcprov`). |
| Проверка обновлений GitHub Releases | По желанию пользователя: по умолчанию раз в 7 дней, настраивается до 30 дней, доступна ручная проверка или полное отключение. Персональные данные не отправляются — выполняется только HTTPS `GET` к API GitHub Releases конкретного приложения. | Отсутствует. |
| Телеметрия, реклама и сторонние SDK | Отсутствуют: нет телеметрии, рекламы, аналитики, crash reporting SDK, Firebase и Google Play Services. | Отсутствуют: нет телеметрии, рекламы, аналитики, crash reporting SDK, Firebase и Google Play Services. |
| Каналы распространения | Прямые релизы на GitHub. | Рекомендуется для F-Droid, IzzyOnDroid и изолированных (air-gapped) устройств. |

### Какую сборку выбрать

- **F-Droid, IzzyOnDroid и air-gapped устройства:** выбирайте `offline` — в манифесте физически нет сетевых разрешений, поэтому система не позволит приложению выйти в сеть.
- **Локальная работа и ручные резервные копии:** выбирайте `offline`, если достаточно локального экспорта/импорта `.phvault` или переноса файлов через Proton Drive (Android SAF bridge).
- **Облачная синхронизация и удалённые серверы:** выбирайте `standard`, если нужна добровольная E2EE-синхронизация (Google Drive, Яндекс Диск, Nextcloud/WebDAV) или доступ к SFTP, FTPS, FTP, WebDAV и SMB в `PharosFiles`.
- **Уведомления о новых версиях:** выбирайте `standard`, если хотите использовать добровольную проверку обновлений через GitHub Releases API (её можно отключить в любой момент).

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

Все 14 APK (7 `standard` + 7 `offline`) из монорепозитория и отдельных репозиториев приложений подписаны одним и тем же ключом.

---

<a id="english-version"></a>

## English version

### Standard vs Offline comparison

| Aspect | `standard` | `offline` |
| --- | --- | --- |
| Apps covered (7) | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles | PharosContacts, PharosDialer, PharosMessages, PharosCalendar, PharosNotes, PharosClock, PharosFiles |
| Manifest permissions | Adds `INTERNET` and `ACCESS_NETWORK_STATE` only for opt-in sync, remote protocols, and update checks. No `USE_EXACT_ALARM` and no `MANAGE_EXTERNAL_STORAGE`. | Zero `INTERNET`, zero `ACCESS_NETWORK_STATE`, zero `USE_EXACT_ALARM`, zero `MANAGE_EXTERNAL_STORAGE`. |
| Cloud E2EE sync | Opt-in (disabled by default): Google Drive (`appDataFolder`, OAuth 2.0 PKCE), Yandex Disk (`app:/` or WebDAV), Nextcloud/WebDAV (TLS required). | Not included. |
| Local export & Proton Drive | Supported: local `.phvault` export/import and Proton Drive via Android SAF bridge. | Supported: local `.phvault` export/import and Proton Drive via Android SAF bridge. |
| PharosFiles remote protocols | SFTP, FTPS, FTP, WebDAV, SMB (with SSH keys and TOFU host verification). | Completely omitted along with remote network libraries (`jsch`, `smbj`, `bcprov`). |
| GitHub Releases update checker | Opt-in: defaults to every 7 days, configurable up to 30 days, manual check, or completely disabled. Sends zero PII (only an HTTPS `GET` to the app's GitHub Releases API endpoint). | Not included. |
| Telemetry, ads & third-party SDKs | None: zero telemetry, zero ads, zero analytics, zero crash reporting SDKs, zero Firebase, zero Google Play Services. | None: zero telemetry, zero ads, zero analytics, zero crash reporting SDKs, zero Firebase, zero Google Play Services. |
| Distribution | Direct GitHub releases. | Recommended for F-Droid, IzzyOnDroid, and air-gapped devices. |

### Which edition to choose

- **F-Droid, IzzyOnDroid, and air-gapped devices:** pick `offline` — the manifest declares no network permissions, so the OS enforces offline operation.
- **Local-only workflows and manual backups:** pick `offline` if local `.phvault` export/import and Proton Drive via the Android SAF bridge cover your needs.
- **Cloud sync and remote file servers:** pick `standard` if you want opt-in E2EE cloud sync (Google Drive, Yandex Disk, Nextcloud/WebDAV) or SFTP, FTPS, FTP, WebDAV, and SMB access in `PharosFiles`.
- **Release update checks:** pick `standard` if you want the opt-in GitHub Releases update checker (can be set to manual or turned off completely).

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

All 14 APKs (7 `standard` + 7 `offline`) across the monorepo and standalone app repositories are signed with the same key.

---

<a id="лицензия-и-атрибуция--license--attribution"></a>

## Лицензия и атрибуция / License & Attribution

- **Лицензия / License:** `GPL-3.0-or-later` (дополнительные условия / Additional Terms: §7(b))
- **Репозиторий / Repository:** <https://github.com/team-ph4r0s/PharosSuite>
- **Авторы / Maintainers:** Pharos Team — `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (аккаунты организации / org accounts: `@team-ph4r0s`, `@ph4r0s-team`)
- **Добровольная поддержка / Voluntary support:** <https://app.lava.top/pharosteam>
