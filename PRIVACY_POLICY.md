# Политика конфиденциальности / Privacy Policy

**PharosContacts & Pharos Suite** — Pharos Team (`https://github.com/team-ph4r0s/AtelierContacts`)

---

## Русская версия

### Общие принципы

Приложения Pharos Suite не содержат телеметрии, аналитики, рекламных идентификаторов, трекеров, SDK отчётов о сбоях, Firebase и Google Play Services. Разработчики Pharos Team не получают доступ к вашим контактам, звонкам, событиям календаря, заметкам или файлам.

### Варианты сборки (`offline` и `standard`)

1. **Сборка `offline`**
   - В манифесте отсутствуют разрешения `INTERNET` и `ACCESS_NETWORK_STATE`.
   - Приложение физически не может выполнять сетевые запросы.
   - Все данные, журнал отмен, настройки и зашифрованные резервные копии хранятся локально на устройстве.

2. **Сборка `standard`**
   - Сетевые разрешения используются исключительно для добровольной сквозной шифрованной (E2EE) синхронизации с тем провайдером, который явно выбрал и настроил пользователь (Google Drive `appDataFolder`, Яндекс Диск `app:/` или WebDAV, Nextcloud/WebDAV).
   - По умолчанию синхронизация выключена, сетевые соединения не устанавливаются.
   - Перед отправкой в облако данные шифруются на устройстве (`AES-256-GCM`); провайдер получает только зашифрованный контейнер.
   - Интеграция с Proton Drive работает через локальный мост Storage Access Framework (SAF) без прямых сетевых вызовов к серверам Proton.
   - Локальный журнал **Network Audit Log** фиксирует исходящие обращения синхронизации (время, узел, тип операции, объём) для проверки пользователем.

### Внешняя ссылка поддержки

Единственная внешняя ссылка в приложении — добровольная поддержка Pharos Team: `https://app.lava.top/pharosteam`. Она открывается системным браузером только после явного нажатия пользователем. Контакты и любые данные приложения при этом не передаются.

### Разрешения Android и удаление данных

Пользователь управляет разрешениями доступа к контактам, журналу вызовов, микрофону (если используется запись в PharosDialer), календарю и хранилищу через настройки Android. Удаление приложения удаляет его локальную базу данных и настройки. Файлы экспорта (vCard, `.phvault`), сохранённые через системный выбор файлов (SAF), остаются под контролем пользователя.

---

## English version

### Core principles

Pharos Suite applications contain zero telemetry, zero analytics, zero advertising IDs, zero trackers, zero crash-reporting SDKs, no Firebase, and no Google Play Services. Pharos Team has no access to your contacts, calls, calendar events, notes, or files.

### Distribution flavors (`offline` vs `standard`)

1. **`offline` flavor**
   - Declares zero network permissions (`INTERNET` and `ACCESS_NETWORK_STATE` are absent).
   - Cannot initiate network connections.
   - All working state, undo history, preferences, and encrypted backups remain strictly on the device.

2. **`standard` flavor**
   - Network access is used exclusively for opt-in end-to-end encrypted (E2EE) sync to the single provider explicitly chosen and configured by the user (Google Drive `appDataFolder`, Yandex Disk `app:/` or WebDAV, or Nextcloud/WebDAV).
   - Sync is disabled by default; no background network traffic occurs until configured and enabled.
   - Payloads are encrypted locally with `AES-256-GCM` before leaving the device. Cloud providers only store ciphertext.
   - Proton Drive integration operates through Android's Storage Access Framework (SAF) bridge without direct calls to Proton servers.
   - A local **Network Audit Log** records sync requests (timestamp, host, operation, byte count) so users can inspect every outbound transfer.

### External support link

The optional support action opens `https://app.lava.top/pharosteam` in the user's chosen browser only after an explicit tap. No contact data or application metadata is included in that request.

### Android permissions & data deletion

Users control runtime permissions for contacts, call logs, microphone (for optional call recording in PharosDialer), calendar, and storage through Android system settings. Uninstalling an app removes its private database, preferences, and stored credentials. Exports created through the system document picker (vCard, `.phvault`) remain under the user's control.
