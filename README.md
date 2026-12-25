<div align="center">

# PharosContacts & Pharos Suite

**Open-source, zero-telemetry Android workspace with offline-first design and opt-in E2EE sync**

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
  · <a href="https://app.lava.top/pharosteam"><strong>Support</strong></a>
</p>

</div>

---

## Pharos Suite

| Icon | Module | Purpose |
| --- | --- | --- |
| <img src="docs/assets/icons/contacts.png" width="36" alt="PharosContacts"> | **PharosContacts** | Local-first address book cleanup, duplicate merging, birthdays, vCard RFC portability, encrypted vault |
| <img src="docs/assets/icons/dialer.png" width="36" alt="PharosDialer"> | **PharosDialer** | T9 search, call history, SIM selection, 3-tier call recording |
| <img src="docs/assets/icons/calendar.png" width="36" alt="PharosCalendar"> | **PharosCalendar** | Offline calendar, recurring events, birthday sync markers |
| <img src="docs/assets/icons/notes.png" width="36" alt="PharosNotes"> | **PharosNotes** | Plain-text and Markdown notes with encrypted vault sync |
| <img src="docs/assets/icons/clock.png" width="36" alt="PharosClock"> | **PharosClock** | Alarms, timers, stopwatch, world clock |
| <img src="docs/assets/icons/files.png" width="36" alt="PharosFiles"> | **PharosFiles** | Local file manager and encrypted backup archive access |

---

<a id="русская-версия"></a>

## Русская версия

**PharosContacts** — ядро открытого пакета **Pharos Suite** от [Pharos Team](https://github.com/team-ph4r0s). Это рабочее пространство для адресной книги, звонков, календаря, заметок, часов и файлов без телеметрии, рекламы, аналитики, Firebase и Google Play Services.

### Варианты сборки (flavors)

- **`offline`** — ноль сетевых разрешений (`INTERNET` и `ACCESS_NETWORK_STATE` отсутствуют в манифесте). Подходит для строго локального использования, F-Droid и полностью изолированных устройств.
- **`standard`** — добровольная сквозная зашифрованная (E2EE) синхронизация только с выбранным пользователем провайдером и встроенный журнал сетевых запросов (Network Audit Log). По умолчанию синхронизация выключена.

### Сквозная шифрованная синхронизация (E2EE)

Данные шифруются на устройстве до отправки в хранилище. Сервер провайдера видит только зашифрованный контейнер.

| Провайдер | Режим | Особенности |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE без Google Play Services |
| Яндекс Диск | `app:/` и WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) или пароль приложения WebDAV |
| Nextcloud / WebDAV | Пользовательский URL | Self-hosted сервер, проверка TLS, выбор папки |
| Proton Drive | SAF Bridge | Экспорт и импорт `.phvault` через системный Storage Access Framework |

### Трёхуровневая запись звонков (PharosDialer)

1. **Уровень 1 — системный аудиоисточник**: попытка захвата стандартными средствами Android (`VOICE_CALL` / `VOICE_COMMUNICATION` / `MIC`) в зависимости от возможностей устройства и политики ОС.
2. **Уровень 2 — системный / OEM / root-путь**: интеграция с поддерживаемыми прошивками и системными профилями, если пользователь явно включил этот режим.
3. **Уровень 3 — внешний SAF-импорт и громкая связь**: явный резервный вариант при аппаратных или системных ограничениях Android.

Запись отключена по умолчанию; пользователь обязан соблюдать применимое законодательство о согласии на запись разговоров.

### Возможности PharosContacts

- Поиск по имени, телефону, заметке и тегам с русско-английской транслитерацией.
- Кластеризация дубликатов по E.164, суффиксу номера, переставленным словам и нечёткому совпадению.
- Очистка неаккуратных имён, недостающего контекста, дней рождения и неформатированных номеров.
- Ежегодные события дней рождения в календаре с устойчивым маркером без дубликатов.
- Импорт и экспорт UTF-8 vCard с ограничением размера и экранированием полей по RFC.
- Зашифрованный vault (`AES-256-GCM`, аутентифицированный заголовок, очистка паролей `CharArray`).

### Сборка

Требования: JDK 17+, Android SDK platform 35+, Gradle Wrapper.

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew assembleRelease
```

Секреты подписи передаются только через переменные окружения (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Ключи и пароли нельзя коммитить. Настройка публичных OAuth Client ID описана в [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Атрибуция форков и поддержка

Проект распространяется по лицензии **GPL-3.0-or-later с дополнительными условиями Section 7(b)**. Форки и производные работы обязаны сохранять уведомления об авторских правах, ссылку на исходный репозиторий `https://github.com/team-ph4r0s/AtelierContacts` и атрибуцию Pharos Team (`@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`) в исходном коде, README и на экране «О приложении».

Поддержать разработку Pharos Team можно добровольно: [https://app.lava.top/pharosteam](https://app.lava.top/pharosteam). Мы просим форки также сохранять эту ссылку (подробности в [NOTICE](NOTICE)).

<a href="#english-version"><img src="https://img.shields.io/badge/English%20version-1D1D1F?style=for-the-badge" alt="English version"></a>

---

<a id="english-version"></a>

## English version

**PharosContacts** is the flagship module of the **Pharos Suite** by [Pharos Team](https://github.com/team-ph4r0s). It provides personal contacts, dialer, calendar, notes, clock, and file tools with zero telemetry, zero ads, zero analytics, no Firebase, and no Google Play Services.

### Distribution flavors

- **`offline`**: zero network permissions (`INTERNET` and `ACCESS_NETWORK_STATE` are absent from the merged manifest). Built for air-gapped use, F-Droid, and strictly local operation.
- **`standard`**: opt-in end-to-end encrypted (E2EE) sync restricted to the single provider the user explicitly configures, plus a local Network Audit Log. Sync is disabled by default.

### End-to-end encrypted sync

All payloads are encrypted locally before upload. Storage providers only ever hold ciphertext containers.

| Provider | Mode | Notes |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE without Google Play Services |
| Yandex Disk | `app:/` and WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) or WebDAV app password |
| Nextcloud / WebDAV | Custom endpoint | Self-hosted server, TLS required, configurable remote folder |
| Proton Drive | SAF Bridge | Export/import `.phvault` containers through Android Storage Access Framework |

### 3-tier call recording (PharosDialer)

1. **Tier 1 — standard Android audio capture**: uses OS-permitted audio sources (`VOICE_CALL`, `VOICE_COMMUNICATION`, or `MIC`) depending on device and OS version.
2. **Tier 2 — OEM / system / root path**: optional integration for devices that expose a supported recording path, enabled only explicitly.
3. **Tier 3 — speakerphone / SAF import fallback**: manual fallback where Android restricts direct call audio capture.

Call recording is off by default. Users are responsible for complying with local call-recording consent laws.

### PharosContacts highlights

- Contact search across names, phone numbers, notes, tags, and Russian/English transliteration.
- Duplicate detection by E.164 normalization, suffix matching, reordered tokens, and fuzzy similarity.
- Cleanup queue for messy names, missing context, missing birthdays, and unformatted numbers.
- Idempotent annual birthday calendar sync with stable markers.
- Size-bounded UTF-8 vCard import/export with RFC field escaping.
- Encrypted vault using `AES-256-GCM`, authenticated header metadata, and `CharArray` password zeroing.

### Build

Requirements: JDK 17+, Android SDK platform 35+, Gradle Wrapper.

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
./gradlew assembleRelease
```

Release signing uses environment variables only (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Never commit keystores, private keys, or passwords. Public OAuth Client ID setup is documented in [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Architecture & security documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — monorepo module layout (`:core:*` and `:app-*`).
- [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md) — 2-minute OAuth PKCE setup for Google Drive and Yandex Disk.
- [SECURITY_AUDIT.md](SECURITY_AUDIT.md) — vault envelope (`PHAR02` planned / `ATEL01` compat), AAD, backup exclusion, and threat boundaries.
- [PRIVACY_POLICY.md](PRIVACY_POLICY.md) — `offline` vs `standard` permissions and data handling.

### License, attribution & support

Licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

Forks and derivative works must retain copyright notices, the original repository URL `https://github.com/team-ph4r0s/AtelierContacts`, and attribution to Pharos Team (`@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`) in source code, README, and the app About screen.

Optional community support link: [https://app.lava.top/pharosteam](https://app.lava.top/pharosteam). Forks are respectfully asked to keep this support link (see [NOTICE](NOTICE)).

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русская%20версия-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
