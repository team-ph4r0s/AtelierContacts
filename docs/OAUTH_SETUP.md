# Настройка OAuth 2.0 PKCE / OAuth Setup Guide

Короткая инструкция для Pharos Team по регистрации публичных Client ID для сборки `standard`. После сборки с этими ID конечные пользователи получают вход в один клик через Android Custom Tabs — без ручного ввода Client ID и без Google Play Services.

`client_secret` **не используется** и **не должен** добавляться в APK или репозиторий: используется Authorization Code Flow с PKCE (`S256`) по RFC 8252 и проверкой `state` за постоянное время.

---

## Русская версия

### 1. Google Drive (`PHAROS_GDRIVE_CLIENT_ID`)

1. Откройте [Google Cloud Console](https://console.cloud.google.com/) и создайте (или выберите) проект Pharos Suite.
2. Включите **Google Drive API** в разделе **APIs & Services -> Library**.
3. Настройте **OAuth consent screen**:
   - Тип: `External`.
   - Укажите название (`Pharos Suite`), email поддержки и ссылку на политику конфиденциальности.
   - Добавьте единственный минимальный scope:
     ```text
     https://www.googleapis.com/auth/drive.appdata
     ```
     (доступ строго к скрытой папке приложения `appDataFolder`, а не ко всему Google Диску пользователя).
4. Перейдите в **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**:
   - Тип приложения: **Desktop app** (для нативного PKCE без Google Play Services) или **Web application** (при использовании фиксированного HTTPS redirect URI).
   - Скопируйте публичный Client ID вида `XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`.
5. Передайте значение как `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Яндекс Диск (`PHAROS_YANDEX_CLIENT_ID`)

1. Откройте [oauth.yandex.ru](https://oauth.yandex.ru/) и нажмите **Создать приложение**.
2. Укажите название (`Pharos Suite`) и платформу (**Веб-сервисы** или **Android** с привязкой package name и SHA-256 подписи).
3. В разделе **Доступ к данным** выберите минимальный scope:
   ```text
   cloud_api:disk.app_folder
   ```
   (доступ строго к изолированной папке `app:/` на Яндекс Диске).
4. Укажите Callback URI, совпадающий с `redirectUri`, передаваемым в `PharosOAuthManager.yandexDiskConfig(...)`.
5. Сохраните приложение и скопируйте **ClientID** как `PHAROS_YANDEX_CLIENT_ID`.

> Альтернатива без OAuth: Яндекс Диск поддерживает WebDAV (`https://webdav.yandex.ru`) по паролю приложения.

### 3. Передача значений в сборку

Все 6 приложений (`:app-contacts`, `:app-dialer`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`) читают `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` из Gradle property или переменной окружения и записывают их в `BuildConfig`.

**Локально** (в `local.properties` или `~/.gradle/gradle.properties` — не коммитится; либо через `-P`):

```properties
PHAROS_GDRIVE_CLIENT_ID=your-google-client-id.apps.googleusercontent.com
PHAROS_YANDEX_CLIENT_ID=your-yandex-client-id
```

**Через переменные окружения**:

```bash
export PHAROS_GDRIVE_CLIENT_ID="your-google-client-id.apps.googleusercontent.com"
export PHAROS_YANDEX_CLIENT_ID="your-yandex-client-id"
```

**В GitHub Actions**:

1. Добавьте `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` в **Settings -> Secrets and variables -> Actions** (так как это публичные ID без секрета, допустимы и Variables, и Secrets).
2. Пробросьте их в `env:` шага сборки в `.github/workflows/android.yml`, когда требуется сборка CI-релизов с готовым входом в один клик.

Если ID не заданы, сборка `standard` продолжает собираться без ошибок. Конечные пользователи никогда не видят и не вводят Client ID вручную: при отсутствии встроенного OAuth ID доступны WebDAV / Nextcloud (включая Яндекс WebDAV) и режим папки через SAF (Google Drive / Proton Drive SAF Bridge).

### 4. Разрешённые хосты (`HostAllowlist`)

`:core:sync` допускает только HTTPS-соединения к документированным адресам провайдеров (и явно настроенному пользователем WebDAV-хосту):

- Google: `accounts.google.com`, `oauth2.googleapis.com`, `www.googleapis.com`
- Яндекс: `oauth.yandex.ru`, `oauth.yandex.com`, `cloud-api.yandex.net`, `uploader.disk.yandex.net`, `downloader.disk.yandex.net` (а также динамические transfer-хосты `*.disk.yandex.net` и `*.yandex.net`), `webdav.yandex.ru`

---

## English version

### 1. Google Drive (`PHAROS_GDRIVE_CLIENT_ID`)

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create or select the Pharos Suite project.
2. Enable **Google Drive API** under **APIs & Services -> Library**.
3. Configure the **OAuth consent screen**:
   - User type: `External`.
   - Set app name (`Pharos Suite`), support email, and privacy policy URL.
   - Add only the single least-privilege scope:
     ```text
     https://www.googleapis.com/auth/drive.appdata
     ```
     (restricts access strictly to the app's hidden `appDataFolder`, not the user's Drive files).
4. Go to **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**:
   - Application type: **Desktop app** (recommended for native PKCE without Play Services) or **Web application** (when using a fixed HTTPS redirect URI).
   - Copy the public Client ID (`XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`).
5. Provide this value as `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Yandex Disk (`PHAROS_YANDEX_CLIENT_ID`)

1. Open [oauth.yandex.ru](https://oauth.yandex.ru/) and create a new application.
2. Name it `Pharos Suite` and choose the target platform (**Web services** or **Android** with your package name and signing SHA-256).
3. Under **Data access**, select only:
   ```text
   cloud_api:disk.app_folder
   ```
   (restricts access strictly to the isolated `app:/` directory).
4. Register the callback URI matching the `redirectUri` passed to `PharosOAuthManager.yandexDiskConfig(...)`.
5. Save and copy the **ClientID** as `PHAROS_YANDEX_CLIENT_ID`.

> Users can also connect Yandex Disk via WebDAV (`https://webdav.yandex.ru`) using an app password without OAuth.

### 3. Passing the IDs to builds

All six app modules (`:app-contacts`, `:app-dialer`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`) read `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` from Gradle properties or environment variables and emit them into `BuildConfig`.

**Local** (`gradle.properties` / `~/.gradle/gradle.properties` / `-P` flag; never commit real build overrides):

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

1. Add `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` under **Settings -> Secrets and variables -> Actions**.
2. Pass them into the assemble step's `env:` block in `.github/workflows/android.yml` when producing CI builds with 1-tap OAuth enabled.

When unset, the `standard` build still compiles cleanly. End users never view or enter a Client ID: without build-time OAuth IDs, they can use WebDAV / Nextcloud (including Yandex WebDAV) or SAF folder sync (Google Drive / Proton Drive SAF Bridge).

### 4. Allowlisted hosts (`HostAllowlist`)

`:core:sync` permits HTTPS traffic only to documented provider hosts (plus explicitly configured user WebDAV hosts):

- Google: `accounts.google.com`, `oauth2.googleapis.com`, `www.googleapis.com`
- Yandex: `oauth.yandex.ru`, `oauth.yandex.com`, `cloud-api.yandex.net`, `uploader.disk.yandex.net`, `downloader.disk.yandex.net` (plus dynamic transfer hosts `*.disk.yandex.net` and `*.yandex.net`), `webdav.yandex.ru`

### Security notes

- Never commit a `client_secret`, refresh token, or OAuth JSON credential file to Git.
- Public Client IDs identify the app registration only; sign-in security uses per-session PKCE (`S256`), constant-time `state` verification, and Android Custom Tabs (`androidx.browser`) with `Intent.ACTION_VIEW` fallback.
- `offline` builds omit `INTERNET` and `ACCESS_NETWORK_STATE` permissions completely, so no OAuth or cloud requests can leave the device.
