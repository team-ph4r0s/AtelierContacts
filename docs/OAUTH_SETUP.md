# Настройка OAuth 2.0 PKCE / OAuth Setup Guide

Инструкция для Pharos Team по регистрации публичных Client ID для сборки `standard` репозитория [github.com/team-ph4r0s/PharosSuite](https://github.com/team-ph4r0s/PharosSuite). С этими ID пользователи входят через Android Custom Tabs в один шаг — без ручного ввода Client ID и без Google Play Services.

`client_secret` не используется и не должен попадать в APK или Git. Вход работает по Authorization Code Flow с PKCE (`S256`, RFC 8252) и проверкой `state` за постоянное время.

---

## Русская версия

### 1. Google Drive (`PHAROS_GDRIVE_CLIENT_ID`)

1. Откройте [Google Cloud Console](https://console.cloud.google.com/) и создайте или выберите проект Pharos Suite.
2. Включите **Google Drive API** в разделе **APIs & Services -> Library**.
3. Настройте **OAuth consent screen**:
   - Тип: `External`.
   - Название приложения: `Pharos Suite`, укажите email поддержки и ссылку на политику конфиденциальности (`https://github.com/team-ph4r0s/PharosSuite/blob/main/PRIVACY_POLICY.md`).
   - Добавьте только минимальный scope:
     ```text
     https://www.googleapis.com/auth/drive.appdata
     ```
     Он ограничивает доступ скрытой папкой приложения `appDataFolder`, не открывая остальные файлы пользователя.
4. Откройте **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**:
   - Тип: **Desktop app** (нативный PKCE без Google Play Services) или **Web application** (при фиксированном HTTPS redirect URI).
   - Скопируйте публичный Client ID вида `XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`.
5. Передайте значение в сборку как `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Яндекс Диск (`PHAROS_YANDEX_CLIENT_ID`)

1. Откройте [oauth.yandex.ru](https://oauth.yandex.ru/) и создайте приложение `Pharos Suite`.
2. Выберите платформу: **Веб-сервисы** или **Android** (с указанием package name и SHA-256 подписи нужного приложения).
3. В разделе **Доступ к данным** оставьте только:
   ```text
   cloud_api:disk.app_folder
   ```
   Это ограничивает доступ изолированной папкой `app:/`.
4. Укажите Callback URI, совпадающий с `redirectUri`, который передаётся в `PharosOAuthManager.yandexDiskConfig(...)`.
5. Сохраните приложение и скопируйте **ClientID** как `PHAROS_YANDEX_CLIENT_ID`.

> Без OAuth Яндекс Диск работает по WebDAV (`https://webdav.yandex.ru`) с паролем приложения.

### 3. Передача значений в сборку

Все 7 приложений (`:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`) читают `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` из Gradle property или переменной окружения и записывают их в `BuildConfig`.

**Локально** (`local.properties`, `~/.gradle/gradle.properties` или флаг `-P`; локальные переопределения не коммитятся):

```properties
PHAROS_GDRIVE_CLIENT_ID=your-google-client-id.apps.googleusercontent.com
PHAROS_YANDEX_CLIENT_ID=your-yandex-client-id
```

**Через переменные окружения:**

```bash
export PHAROS_GDRIVE_CLIENT_ID="your-google-client-id.apps.googleusercontent.com"
export PHAROS_YANDEX_CLIENT_ID="your-yandex-client-id"
```

**В GitHub Actions:**

1. Добавьте `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` в **Settings -> Secrets and variables -> Actions** (это публичные идентификаторы без секрета, подходят и Variables, и Secrets).
2. Пробросьте их в `env:` шага сборки в `.github/workflows/android.yml`.

Если ID не заданы, `standard` всё равно собирается без ошибок. Пользователи никогда не вводят Client ID вручную: без встроенных OAuth ID им доступны WebDAV / Nextcloud (включая Яндекс WebDAV) и синхронизация через папку SAF (Google Drive / Proton Drive SAF Bridge).

### 4. Разрешённые хосты (`HostAllowlist`)

`:core:sync` допускает HTTPS-соединения только к документированным адресам провайдеров и к явно заданному пользователем WebDAV-хосту:

- Google: `accounts.google.com`, `oauth2.googleapis.com`, `www.googleapis.com`
- Яндекс: `oauth.yandex.com`, `oauth.yandex.ru`, `cloud-api.yandex.net`, `uploader.disk.yandex.net`, `downloader.disk.yandex.net`, `webdav.yandex.ru` (а также динамические transfer-хосты `*.disk.yandex.net` и `*.yandex.net` для провайдера `YANDEX_DISK`)

### Безопасность

- Не коммитьте `client_secret`, refresh-токены и JSON-файлы учётных данных OAuth.
- Защита входа обеспечивается одноразовым PKCE (`S256`), проверкой `state` за постоянное время и запуском через Android Custom Tabs (`androidx.browser`) с резервным `Intent.ACTION_VIEW`.
- Сборка `offline` не запрашивает `INTERNET` и `ACCESS_NETWORK_STATE`, поэтому OAuth и любые сетевые вызовы в ней заблокированы на уровне ОС.

---

## English version

Reference for Pharos Team maintainers registering public OAuth Client IDs for the `standard` builds of [github.com/team-ph4r0s/PharosSuite](https://github.com/team-ph4r0s/PharosSuite). Builds compiled with these IDs let users sign in through Android Custom Tabs without entering a Client ID manually and without Google Play Services.

Do not use or commit a `client_secret`. Sign-in runs over Authorization Code Flow with PKCE (`S256`, RFC 8252) and constant-time `state` verification.

### 1. Google Drive (`PHAROS_GDRIVE_CLIENT_ID`)

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create or select the Pharos Suite project.
2. Enable **Google Drive API** under **APIs & Services -> Library**.
3. Configure the **OAuth consent screen**:
   - User type: `External`.
   - App name: `Pharos Suite`, support email, and privacy policy URL (`https://github.com/team-ph4r0s/PharosSuite/blob/main/PRIVACY_POLICY.md`).
   - Add only the single least-privilege scope:
     ```text
     https://www.googleapis.com/auth/drive.appdata
     ```
     Access stays restricted to the app's hidden `appDataFolder`, not the user's Drive files.
4. Open **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**:
   - Application type: **Desktop app** (native PKCE without Play Services) or **Web application** (fixed HTTPS redirect URI).
   - Copy the public Client ID (`XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`).
5. Pass the value into builds as `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Yandex Disk (`PHAROS_YANDEX_CLIENT_ID`)

1. Open [oauth.yandex.ru](https://oauth.yandex.ru/) and register `Pharos Suite`.
2. Pick **Web services** or **Android** (with package name and signing SHA-256 for the target app).
3. Under **Data access**, select only:
   ```text
   cloud_api:disk.app_folder
   ```
   Access stays confined to the isolated `app:/` directory.
4. Register the callback URI matching the `redirectUri` passed to `PharosOAuthManager.yandexDiskConfig(...)`.
5. Save and copy **ClientID** as `PHAROS_YANDEX_CLIENT_ID`.

> Users can also connect Yandex Disk via WebDAV (`https://webdav.yandex.ru`) with an app password instead of OAuth.

### 3. Passing the IDs to builds

All 7 app modules (`:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`) read `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` from Gradle properties or environment variables and emit them into `BuildConfig`.

**Local** (`local.properties`, `~/.gradle/gradle.properties`, or `-P`; keep overrides out of Git):

```properties
PHAROS_GDRIVE_CLIENT_ID=your-google-client-id.apps.googleusercontent.com
PHAROS_YANDEX_CLIENT_ID=your-yandex-client-id
```

**Environment variables:**

```bash
export PHAROS_GDRIVE_CLIENT_ID="your-google-client-id.apps.googleusercontent.com"
export PHAROS_YANDEX_CLIENT_ID="your-yandex-client-id"
```

**GitHub Actions:**

1. Add `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` under **Settings -> Secrets and variables -> Actions** (public identifiers without a secret work as either Variables or Secrets).
2. Wire them into the assemble step's `env:` block in `.github/workflows/android.yml`.

If left unset, `standard` still builds cleanly. End users never see or enter a Client ID: without build-time OAuth IDs, WebDAV / Nextcloud (including Yandex WebDAV) and SAF folder sync (Google Drive / Proton Drive SAF Bridge) remain available.

### 4. Allowlisted hosts (`HostAllowlist`)

`:core:sync` allows HTTPS traffic only to documented provider hosts plus explicitly configured user WebDAV hosts:

- Google: `accounts.google.com`, `oauth2.googleapis.com`, `www.googleapis.com`
- Yandex: `oauth.yandex.com`, `oauth.yandex.ru`, `cloud-api.yandex.net`, `uploader.disk.yandex.net`, `downloader.disk.yandex.net`, `webdav.yandex.ru` (plus dynamic transfer hosts `*.disk.yandex.net` and `*.yandex.net` when provider is `YANDEX_DISK`)

### Security notes

- Never commit a `client_secret`, refresh token, or OAuth JSON credential file.
- Sign-in security relies on per-session PKCE (`S256`), constant-time `state` comparison, and Android Custom Tabs (`androidx.browser`) with `Intent.ACTION_VIEW` fallback.
- `offline` builds omit `INTERNET` and `ACCESS_NETWORK_STATE`, so Android blocks OAuth and all outbound network traffic at the OS level.
