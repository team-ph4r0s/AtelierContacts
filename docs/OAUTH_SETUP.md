# Настройка OAuth 2.0 PKCE / OAuth Setup Guide

Короткая инструкция (около 2 минут) для Pharos Team, чтобы зарегистрировать публичные Client ID для сборки `standard`. После этого конечные пользователи получают вход в один клик без ручного ввода Client ID.

Client Secret **не используется** и **не должен** добавляться в APK: мобильные клиенты используют Authorization Code Flow с PKCE (`S256`) по RFC 8252 и без Google Play Services.

---

## Русская версия

### 1. Google Drive (`PHAROS_GDRIVE_CLIENT_ID`)

1. Откройте [Google Cloud Console](https://console.cloud.google.com/) и создайте (или выберите) проект Pharos Suite.
2. Включите **Google Drive API** в разделе **APIs & Services -> Library**.
3. Настройте **OAuth consent screen**:
   - Тип: `External`.
   - Заполните название (`Pharos Suite`), email поддержки и ссылку на политику конфиденциальности.
   - Добавьте единственный минимальный scope:
     ```text
     https://www.googleapis.com/auth/drive.appdata
     ```
     (приложение видит только собственную скрытую папку `appDataFolder`, а не весь Диск пользователя).
4. Перейдите в **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**:
   - Application type: **Desktop app** (или **Web application**, если используете фиксированный HTTPS redirect proxy; для нативного PKCE без Play Services предпочтителен **Desktop app** / loopback либо custom URI scheme).
   - Для типа **Desktop app** Google выдаёт публичный Client ID вида `XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`.
5. Скопируйте полученный Client ID как `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Яндекс Диск (`PHAROS_YANDEX_CLIENT_ID`)

1. Откройте [oauth.yandex.ru](https://oauth.yandex.ru/) и нажмите **Создать приложение**.
2. Укажите название (`Pharos Suite`) и платформу **Веб-сервисы** (или **Android** при привязке package name и SHA-256 подписи).
3. В разделе **Доступ к данным** отметьте минимальный scope:
   ```text
   cloud_api:disk.app_folder
   ```
   (доступ только к изолированной папке приложения `app:/` на Яндекс Диске).
4. Укажите Callback URI приложения (тот же redirect URI, который сконфигурирован в `:core:sync` для OAuth callback).
5. Сохраните приложение и скопируйте **ClientID** как `PHAROS_YANDEX_CLIENT_ID`.

> Альтернатива без OAuth: Яндекс Диск поддерживает WebDAV (`https://webdav.yandex.ru`) по паролю приложения.

### 3. Куда передать значения

**Локально** (в `local.properties` — файл в `.gitignore`, не коммитится):

```properties
PHAROS_GDRIVE_CLIENT_ID=your-google-client-id.apps.googleusercontent.com
PHAROS_YANDEX_CLIENT_ID=your-yandex-client-id
```

**Через переменные окружения**:

```bash
export PHAROS_GDRIVE_CLIENT_ID="your-google-client-id.apps.googleusercontent.com"
export PHAROS_YANDEX_CLIENT_ID="your-yandex-client-id"
```

**В GitHub Actions**: добавьте `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` в **Settings -> Secrets and variables -> Actions** (так как это публичные ID без секрета, допустимы и Variables, и Secrets).

Если значения не заданы, сборка `standard` продолжает компилироваться: в UI синхронизации пользователь может ввести собственный Client ID или выбрать WebDAV / Proton Drive SAF Bridge.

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
   - Application type: **Desktop app** (recommended for native PKCE without Play Services using loopback redirect, or **Web application** if hosting a fixed redirect URI).
   - Copy the generated public Client ID (`XXXXXXXXXXXX-xxxxxxxx.apps.googleusercontent.com`).
5. Save this value as `PHAROS_GDRIVE_CLIENT_ID`.

### 2. Yandex Disk (`PHAROS_YANDEX_CLIENT_ID`)

1. Open [oauth.yandex.ru](https://oauth.yandex.ru/) and create a new application.
2. Name it `Pharos Suite` and choose the target platform (**Web services** or **Android** with your package name and signing SHA-256).
3. Under **Data access**, select only:
   ```text
   cloud_api:disk.app_folder
   ```
   (restricts access to the isolated `app:/` directory).
4. Register the callback URI matching the redirect URI configured in `:core:sync`.
5. Copy the **ClientID** as `PHAROS_YANDEX_CLIENT_ID`.

> Users can also connect Yandex Disk via WebDAV (`https://webdav.yandex.ru`) using an app password without OAuth.

### 3. Passing the IDs to builds

**Local (`local.properties`, gitignored):**

```properties
PHAROS_GDRIVE_CLIENT_ID=your-google-client-id.apps.googleusercontent.com
PHAROS_YANDEX_CLIENT_ID=your-yandex-client-id
```

**Environment variables:**

```bash
export PHAROS_GDRIVE_CLIENT_ID="your-google-client-id.apps.googleusercontent.com"
export PHAROS_YANDEX_CLIENT_ID="your-yandex-client-id"
```

**GitHub Actions:** store `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` in **Settings -> Secrets and variables -> Actions**.

When unset, the `standard` build still compiles cleanly; users can enter their own Client ID in sync settings or use WebDAV / Proton Drive SAF Bridge.

### Security notes

- Never commit a `client_secret`, refresh token, or OAuth JSON credential file to Git.
- Public Client IDs identify the app registration only; authorization security is enforced by per-session PKCE (`S256`) and state verification.
- The `offline` flavor excludes OAuth and networking classes completely.
