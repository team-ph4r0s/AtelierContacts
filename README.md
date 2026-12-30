<div align="center">

# Pharos Suite

**Open-source Android suite: offline-first core, zero telemetry, opt-in E2EE sync**

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русский-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
<a href="#english-version"><img src="https://img.shields.io/badge/English-1D1D1F?style=for-the-badge" alt="English version"></a>
<a href="https://github.com/team-ph4r0s/PharosSuite/actions"><img src="https://img.shields.io/github/actions/workflow/status/team-ph4r0s/PharosSuite/android.yml?branch=main&style=for-the-badge&label=CI" alt="CI"></a>
<a href="https://github.com/team-ph4r0s/PharosSuite/releases"><img src="https://img.shields.io/github/v/release/team-ph4r0s/PharosSuite?style=for-the-badge&label=Releases" alt="Releases"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-315A9D?style=for-the-badge" alt="GPL-3.0-or-later"></a>

<p>
  <a href="https://github.com/team-ph4r0s/PharosSuite/releases"><strong>Releases</strong></a>
  · <a href="docs/EDITIONS.md"><strong>Standard vs Offline</strong></a>
  · <a href="docs/ARCHITECTURE.md"><strong>Architecture</strong></a>
  · <a href="docs/OAUTH_SETUP.md"><strong>OAuth Setup</strong></a>
  · <a href="SECURITY_AUDIT.md"><strong>Security Audit</strong></a>
  · <a href="PRIVACY_POLICY.md"><strong>Privacy</strong></a>
  · <a href="CONTRIBUTING.md"><strong>Contributing</strong></a>
  · <a href="CHANGELOG.md"><strong>Changelog</strong></a>
  · <a href="https://app.lava.top/pharosteam"><strong>Support</strong></a>
</p>

</div>

---

<a id="русская-версия"></a>

## Русская версия

**Pharos Suite** v2.2.0 (`versionCode 4`, `versionName 2.2.0`) — набор из **13 Gradle-модулей** (`5` общих библиотек `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, `:core:interop` и **8 приложений / 15 APK**: 7 основных приложений в сборках `standard` и `offline`, плюс опциональный хаб и верифицируемый установщик обновлений **`PharosSuite`** в сборке `standard`). Во всех модулях отсутствуют телеметрия, реклама, аналитика, crash-репортеры, Firebase и Google Play Services.

Пакет разрабатывают **3 разработчика** — [`@Johnny-Wickky`](https://github.com/Johnny-Wickky), [`@bezpaniki-arch`](https://github.com/bezpaniki-arch) и [`@ghostoftheeleven`](https://github.com/ghostoftheeleven) — в рамках **Pharos Team** (две организации на GitHub: [`@team-ph4r0s`](https://github.com/team-ph4r0s) и [`@ph4r0s-team`](https://github.com/ph4r0s-team)).

### Хаб и центр обновлений: PharosSuite

#### <img src="docs/assets/icons/suite.png" width="26" height="26" alt="PharosSuite"> PharosSuite (`:app-suite` · `#0F4C81` · только `standard`)

| Иконка | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/assets/icons/suite.png" width="96" height="96" alt="PharosSuite"> | Опциональный единый хаб и центр обновлений для всех приложений пакета из официальных релизов GitHub. Определяет установленные редакции (`standard` / `offline`), показывает историю изменений и загружает APK только по HTTPS с allowlist-хостов GitHub.<br><br>**Даже `offline`-версии приложений (без разрешения `INTERNET`) можно обновлять через `PharosSuite`**: перед передачей в системный установщик Android проверяются контрольная сумма SHA-256 из `SHA256SUMS.txt`, закреплённый отпечаток сертификата подписи (один подписант), отсутствие даунгрейда и отсутствие `INTERNET` в манифесте `offline`-APK. Само `offline`-приложение никогда не получает сетевых разрешений.<br><br>В каталог также включён отдельный офлайн-просмотрщик **[Arca](https://github.com/team-ph4r0s/arca)** (`org.arca.viewer`, 0 разрешений, только офлайн, проверка `.apk.sha256` и отдельный закреплённый сертификат подписи SHA-256; прямая ссылка `pharos-suite://app/arca`).<br><br>Прямая загрузка APK из GitHub Releases каждого отдельного приложения остаётся полностью доступной — установка `PharosSuite` необязательна.<br><br><a href="https://github.com/team-ph4r0s/PharosSuite/releases/latest/download/app-suite-standard-release.apk"><img src="https://img.shields.io/badge/PharosSuite_APK-0F4C81?style=flat-square" alt="PharosSuite APK"></a> <a href="https://github.com/team-ph4r0s/PharosSuite/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> |

### Живые демо-сценарии (GIF)

Записи экранов с основными рабочими сценариями Pharos Suite.

<div align="center">

<table>
  <tr>
    <td align="center" width="250"><img src="docs/screenshots/demo-suite-hub.gif" width="220" alt="PharosSuite: хаб, офлайн-обновления и карточка Arca"><br><sub><strong>PharosSuite</strong><br>Хаб, офлайн-обновления и карточка Arca в каталоге</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-contacts-notes.gif" width="220" alt="PharosContacts: перенос, настройки и передача в PharosNotes"><br><sub><strong>PharosContacts и PharosNotes</strong><br>Перенос и настройки контактов, передача в заметку</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-notes-voice.gif" width="220" alt="PharosNotes: настройки, светлая и тёмная темы, голосовые заметки и Arca"><br><sub><strong>PharosNotes</strong><br>Настройки, тёмная и светлая темы, голосовые заметки и Arca</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="250"><img src="docs/screenshots/demo-files-cipher.gif" width="220" alt="PharosFiles: выбор шифра для зашифрованного контейнера .phvault"><br><sub><strong>PharosFiles</strong><br>Выбор шифра <code>.phvault</code>: <code>AES-256-GCM</code>, «Кузнечик», «Каскад»</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-messages-arca.gif" width="220" alt="PharosMessages: изоляция MMS через Arca и резервный режим isolatedProcess"><br><sub><strong>PharosMessages</strong><br>Изоляция MMS через Arca и резервный <code>isolatedProcess</code></sub></td>
  </tr>
</table>

</div>

#### Ключевые экраны

<div align="center">

<table>
  <tr>
    <td align="center" width="265"><img src="docs/screenshots/suite-catalog.png" width="240" alt="PharosSuite: каталог приложений и Arca"><br><sub><strong>PharosSuite</strong><br>Каталог пакета и карточка Arca</sub></td>
    <td align="center" width="265"><img src="docs/screenshots/files-cipher-selector.png" width="240" alt="PharosFiles: выбор шифра для контейнера .phvault"><br><sub><strong>PharosFiles</strong><br>Выбор шифра для <code>.phvault</code></sub></td>
    <td align="center" width="265"><img src="docs/screenshots/messages-arca-settings.png" width="240" alt="PharosMessages: настройки безопасного открытия MMS через Arca"><br><sub><strong>PharosMessages</strong><br>Настройки Arca и <code>isolatedProcess</code></sub></td>
  </tr>
</table>

</div>

### Приложения пакета

#### <img src="docs/assets/icons/contacts.png" width="26" height="26" alt="PharosContacts"> PharosContacts (`:app-contacts` · `#1D5BD6`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/contacts-light.png" width="180" alt="PharosContacts (светлая тема)"> | Поиск по имени, номеру, заметкам и тегам с RU/EN-транслитерацией; кластеризация дубликатов; очередь очистки данных; идемпотентная синхронизация дней рождения с календарём; импорт и экспорт UTF-8 vCard; QR-обмен контактами; импорт с SIM; корзина и отмена действий; виджеты избранного и быстрого контакта; шифрованный vault (`PHAR02` / `ATEL01`); действие «Создать заметку» для перехода в `PharosNotes`.<br><br><a href="https://github.com/team-ph4r0s/PharosContacts/releases/latest/download/app-contacts-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-1D5BD6?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosContacts/releases/latest/download/app-contacts-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosContacts/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosContacts"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/dialer.png" width="26" height="26" alt="PharosDialer"> PharosDialer (`:app-dialer` · `#0B7550`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/dialer-keypad.png" width="180" alt="PharosDialer (клавиатура T9)"> | Клавиатура T9 (кириллица и латиница); быстрый набор; журнал звонков; режим звонилки по умолчанию и фильтрация вызовов (`PharosCallScreeningService`); чёрный список; экран активного вызова; зашифрованное хранилище записей; экран 10-секундной диагностики; трёхуровневая запись звонков (выключена по умолчанию: стандартные аудиоисточники Android, системный/OEM/root-путь при явном включении, громкая связь / ручной SAF-импорт); действие «Создать заметку» для перехода в `PharosNotes`. Перед включением правил (атомарное подтверждение), ручной записи или диагностики показывается обязательное юридическое уведомление: запись без согласия может быть незаконной и выполняется на риск пользователя.<br><br><a href="https://github.com/team-ph4r0s/PharosDialer/releases/latest/download/app-dialer-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-0B7550?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosDialer/releases/latest/download/app-dialer-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosDialer/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosDialer"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/messages.png" width="26" height="26" alt="PharosMessages"> PharosMessages (`:app-messages` · `#2563EB`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/messages-spam.png" width="180" alt="PharosMessages (спам и карантин)"> | Клиент SMS/MMS по умолчанию (уведомление об исключительности роли `ROLE_SMS`): список диалогов с **наблюдением за входящими SMS в реальном времени** (`ContentObserver`), подстановкой имён контактов и **дедупликацией номеров `+7` / `8`**; просмотр и отправка сообщений, заблокированные сообщения и настраиваемый спам-фильтр; извлечение одноразовых кодов (OTP) для RU/EN с фильтрацией ложных срабатываний; локальная проверка безопасности ссылок без сетевых запросов и DNS; расчёт кодировки и сегментов GSM-7 / UCS-2; действие «Создать заметку» для перехода в `PharosNotes`.<br><br>**Безопасное открытие MMS-вложений только через Arca (включено по умолчанию):** вложения копируются в `cacheDir/mms_handoff/` (автоудаление через 5 минут) только после предварительной проверки подписи `org.arca.viewer` и передаются в Arca без декодирования недоверенных файлов в основном процессе. Для этого режима требуется установить **Arca** (через `PharosSuite` или GitHub Releases); при отсутствии Arca или неофициальной подписи в списке диалогов отображается **баннер проверки Arca**. Опциональный резервный режим (при отключении «только Arca») направляет вложения в изолированный `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`) для базовой проверки сигнатур/скриптов/макросов/MIME/bidi, перекодирования безопасных изображений в PNG без EXIF (`<= 768 px / 512 КиБ`) и блокировки опасных или неподдерживаемых Office/PDF/ZIP.<br><br><a href="https://github.com/team-ph4r0s/PharosMessages/releases/latest/download/app-messages-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-2563EB?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosMessages/releases/latest/download/app-messages-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosMessages/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosMessages"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/calendar.png" width="26" height="26" alt="PharosCalendar"> PharosCalendar (`:app-calendar` · `#0B7A8C`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/calendar-month.png" width="180" alt="PharosCalendar (месяц)"> | Представления «Повестка», «Месяц», временная сетка и годовая тепловая карта; кодек RFC 5545 (`.ics`); повторяющиеся события; быстрый ввод на естественном языке (RU/EN); поиск свободных окон; напоминания; виджеты повестки и компактного месяца; действие «Создать заметку» для перехода в `PharosNotes`.<br><br><a href="https://github.com/team-ph4r0s/PharosCalendar/releases/latest/download/app-calendar-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-0B7A8C?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar/releases/latest/download/app-calendar-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/notes.png" width="26" height="26" alt="PharosNotes"> PharosNotes (`:app-notes` · `#9C580C`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/notes-dark.png" width="180" alt="PharosNotes (тёмная тема)"> | Полнотекстовый поиск Room FTS4 (`UNICODE61`); **удобство на уровне Easy Notes** (быстрое создание, интерактивные чек-листы прямо на карточках, стили бумаги, пресеты шрифтов, векторные бейджи, перетаскивание карточек, встроенные напоминания и виджеты главного экрана); Markdown-блоки, таблицы и шаблоны; вики-ссылки с обратными ссылками и графом; **настраиваемые цветные связи графа** (режимы «Авто», «По тегу», «По блокноту», «Направление», 7 цветовых пресетов и пользовательские подписи рёбер); **приём команды «Создать заметку»** из `PharosContacts`, `PharosDialer`, `PharosMessages` и `PharosCalendar` с автоматическими тегами и контекстом; история ревизий; наброски (canvas), **встроенные голосовые заметки** (интерактивная волновая шкала из 48 столбцов с перемоткой касанием и перетаскиванием, скорость `1× / 1.5× / 2×`, захват амплитуды при записи, защита аудиовложений в locked-заметках и обязательное юридическое уведомление о согласии) и файловые вложения (**открытие неголосовых вложений только через Arca включено по умолчанию**; требуется установка `org.arca.viewer`, при неофициальной подписи выводится предупреждение); шифрование закрытых заметок с **очисткой открытого текста и тегов** в доменной модели; безопасный экспорт в Markdown (YAML frontmatter), plain text, автономный HTML5 (без JS и внешних ресурсов), ZIP и A4 PDF.<br><br><a href="https://github.com/team-ph4r0s/PharosNotes/releases/latest/download/app-notes-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-9C580C?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosNotes/releases/latest/download/app-notes-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosNotes/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosNotes"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/clock.png" width="26" height="26" alt="PharosClock"> PharosClock (`:app-clock` · `#3B4FD8`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/clock-alarms.png" width="180" alt="PharosClock (будильники)"> | Будильники (повтор по дням, нарастание громкости, задача на выключение, восстановление после перезагрузки); мировое время; таймеры; секундомер.<br><br><a href="https://github.com/team-ph4r0s/PharosClock/releases/latest/download/app-clock-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-3B4FD8?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosClock/releases/latest/download/app-clock-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosClock/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosClock"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/files.png" width="26" height="26" alt="PharosFiles"> PharosFiles (`:app-files` · `#334155`)

| Скриншот | Возможности и загрузка |
| :---: | :--- |
| <img src="docs/screenshots/files-browse.png" width="180" alt="PharosFiles (обзор файлов)"> | Локальный файловый менеджер: **раздел «Недавние» с категориями и индикатором хранилища**, **30-дневная корзина**, **отменяемая очередь передач**, многовкладочный обзор, SD/OTG-тома, поиск и сортировка; опциональный доступ ко всем файлам (`MANAGE_EXTERNAL_STORAGE` — **строго только в `PharosFiles`**, с полноценным резервным режимом Android SAF). **Живые зашифрованные директории-сейфы в стиле Cryptomator** (`PHRK02`, биометрическая разблокировка, автоблокировка) с опциональным доступом через системный **`DocumentsProvider`** без записи открытого текста на диск; архивы ZIP и TAR (с защитой от path traversal); зашифрованные контейнеры `.phvault` с выбором шифра (`AES-256-GCM` `PHAR02`, **ГОСТ Р 34.12-2015 «Кузнечик»** `PHAR03`, **каскад `AES-256-GCM + Кузнечик`** `PHAR03`); контрольные суммы SHA-256 и SHA-512; **открытие документов и вложений только через Arca включено по умолчанию** (требуется установленный `org.arca.viewer`, проверка закреплённой подписи). В сборке `standard` добавлены удалённые клиенты **SFTP, FTPS (`TLSv1.2+` / `PBSZ 0` / `PROT P`), FTP (с явным предупреждением), WebDAV и SMB (обязательная подпись, шифрование SMB3 по умолчанию)**, менеджер **SSH-ключей**, хранение секретов в `AndroidKeyStore` (без автоподстановки) и проверка отпечатков хоста **TOFU**; в сборке `offline` сетевой код полностью исключён на этапе компиляции.<br><br><a href="https://github.com/team-ph4r0s/PharosFiles/releases/latest/download/app-files-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-334155?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosFiles/releases/latest/download/app-files-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-475569?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosFiles/releases"><img src="https://img.shields.io/badge/All_Releases-64748B?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosFiles"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

### Варианты сборки: Standard и Offline

Полное сравнение разрешений, зависимостей и исходных деревьев приведено в [docs/EDITIONS.md](docs/EDITIONS.md).

| Вариант | Разрешения и состав | Назначение |
| --- | --- | --- |
| `offline` | **`0` активных сетевых разрешений** (без `INTERNET` и `ACCESS_NETWORK_STATE`), без `USE_EXACT_ALARM`; опциональное `MANAGE_EXTERNAL_STORAGE` строго только в `PharosFiles` (резерв — Android SAF); сетевые клиенты `PharosFiles`, E2EE-синхронизация и проверка обновлений исключены | Строго локальная работа, F-Droid, изолированные устройства |
| `standard` | `INTERNET` и `ACCESS_NETWORK_STATE` только для добровольных операций (выключены по умолчанию); без `USE_EXACT_ALARM`; опциональное `MANAGE_EXTERNAL_STORAGE` строго только в `PharosFiles` | E2EE-синхронизация, проверка релизов без PII, локальный Network Audit Log и удалённые протоколы в `PharosFiles` |

Во всех **13 модулях** действуют единые меры безопасности: `android:allowBackup="false"` (`8/8`), `android:usesCleartextTraffic="false"` (`8/8`), исключение резервных копий и переноса данных (`data_extraction_rules.xml`), а также защита экрана `PharosPrivacyShield` (`FLAG_SECURE`) на основных экранах и чувствительных диалогах.

### Сквозная шифрованная синхронизация (E2EE)

Данные шифруются на устройстве до отправки (контейнер `PHAR02`, потоковый `AES-256-GCM`, совместимость чтения с `ATEL01`; в `PharosFiles` для архивов `.phvault` доступен `PHAR03`, а для живых директорий-сейфов — `PHRK02` с `AES-256-GCM`, ГОСТ Р 34.12-2015 «Кузнечик» и каскадом `AES-256-GCM + Кузнечик`). Удалённый сервер видит только шифротекст.

| Провайдер | Режим | Особенности |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE без Google Play Services |
| Яндекс Диск | `app:/` и WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) или пароль приложения WebDAV |
| Nextcloud / WebDAV | Пользовательский URL | Self-hosted сервер, обязательный TLS, настраиваемая папка |
| Proton Drive | SAF Bridge | Экспорт и импорт `.phvault` через системный Storage Access Framework |

### Проверка обновлений и межмодульная интеграция

- **Проверка релизов без PII** (только `standard`): обращается исключительно к публичному API релизов GitHub без идентификаторов устройства и аккаунта. Интервал настраивается: каждые `7`, `14`, `21` или `30` дней, только вручную или полностью выключено. В `offline` отключена на уровне сборки, но обновления по-прежнему можно получать через опциональный **`PharosSuite`**.
- **Верифицируемое обновление через `PharosSuite`** (`standard`): скачивает `SHA256SUMS.txt` и APK с allowlist-хостов GitHub, сверяет SHA-256, сертификат подписи и отсутствие `INTERNET` для `offline`-сборок перед запуском `PackageInstaller.Session`. Прямые загрузки со страниц GitHub Releases каждого приложения сохраняются.
- **Межмодульная интеграция** (`:core:interop`): deep links между приложениями (`PharosDeepLink` / `PharosInteropRouter`), реестр `PharosSuiteApps` (включая хаб `pharos-suite://`), мост **`ArcaSafeOpener`** для безопасной передачи вложений в **[Arca](https://github.com/team-ph4r0s/arca)** (`org.arca.viewer`: парсеры на безопасном Rust, эфемерная Wasm-песочница без импортов, Android `isolatedProcess` Wall 0, 0 разрешений, только офлайн; отдельный закреплённый сертификат SHA-256 и deep link `pharos-suite://app/arca`) и единый формат резервной копии пакета `PHSTE1`, упаковываемый в зашифрованный контейнер `PHAR02`.

### Сборка (13 Gradle-модулей / 8 приложений / 15 APK)

Требования: JDK 17+, Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`), Gradle Wrapper.

```bash
./gradlew assembleOfflineRelease
./gradlew assembleStandardRelease
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Текущая версия пакета: **`v2.2.0`** (`versionCode 4`, `versionName 2.2.0`). Размеры подписанных релизных R8 APK (`15` APK): **`offline` (7 APK) — `17.74 MB`**, **`standard` (7 основных APK) — `19.55 MB`**, **`PharosSuite` (1 APK) — `2.47 MB`** (итого 15 APK — **`39.75 MB`**). Контрольные суммы публикуются в `SHA256SUMS.txt` каждого релиза. Параметры подписи передаются только через переменные окружения (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Ключи и пароли не коммитятся. Настройка OAuth Client ID описана в [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Лицензия, атрибуция (GPL-3.0 §7(b)) и поддержка

Проект распространяется по лицензии **GPL-3.0-or-later с дополнительными условиями Section 7(b) (Appropriate Legal Notices)** — см. [LICENSE](LICENSE) и [NOTICE](NOTICE).

При распространении изменённых версий, форков и производных работ необходимо сохранять:
- уведомления об авторских правах и текст GPL-3.0-or-later;
- ссылку на исходный репозиторий: `https://github.com/team-ph4r0s/PharosSuite` (ранее `AtelierContacts`);
- атрибуцию Pharos Team: две организации (`@team-ph4r0s`, `@ph4r0s-team`) и три разработчика (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`);
- ссылку поддержки проекта: `https://app.lava.top/pharosteam` (для конечных пользователей поддержка строго добровольна; см. [NOTICE](NOTICE)).

Эти уведомления должны сохраняться в исходном коде, в README и на экране «О приложении» (Appropriate Legal Notices).

<a href="#english-version"><img src="https://img.shields.io/badge/English%20version-1D1D1F?style=for-the-badge" alt="English version"></a>

---

<a id="english-version"></a>

## English version

**Pharos Suite** v2.2.0 (`versionCode 4`, `versionName 2.2.0`) consists of **13 Gradle modules** (`5` shared libraries: `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, `:core:interop`, plus **8 apps / 15 APKs**: 7 standalone apps in both `standard` and `offline` editions, and the optional **`PharosSuite`** hub and verified updater app in `standard` only). Every module ships with zero telemetry, zero ads, zero analytics, zero crash-reporting SDKs, no Firebase, and no Google Play Services.

The suite is built by **3 developers** — [`@Johnny-Wickky`](https://github.com/Johnny-Wickky), [`@bezpaniki-arch`](https://github.com/bezpaniki-arch), and [`@ghostoftheeleven`](https://github.com/ghostoftheeleven) — under **Pharos Team** (two GitHub organization accounts: [`@team-ph4r0s`](https://github.com/team-ph4r0s) and [`@ph4r0s-team`](https://github.com/ph4r0s-team)).

### Hub & Verified Updater: PharosSuite

#### <img src="docs/assets/icons/suite.png" width="26" height="26" alt="PharosSuite"> PharosSuite (`:app-suite` · `#0F4C81` · `standard` only)

| Icon | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/assets/icons/suite.png" width="96" height="96" alt="PharosSuite"> | Optional unified GitHub hub and verified updater for every app in the suite. Detects installed editions (`standard` / `offline`), displays recent release changelogs, and downloads APKs over HTTPS strictly from allowlisted GitHub hosts.<br><br>**Even `offline` editions (without `INTERNET`) can still be updated through `PharosSuite`**: before handing an APK to the Android installer, `PharosSuite` verifies the SHA-256 checksum from `SHA256SUMS.txt`, the pinned single-signer release certificate, non-downgrade `versionCode`, and that `offline` APKs do not declare `INTERNET`. Installed `offline` apps never gain network permissions.<br><br>The catalog also includes the standalone offline viewer **[Arca](https://github.com/team-ph4r0s/arca)** (`org.arca.viewer`, 0 permissions, offline-only, `.apk.sha256` verification, separate pinned signing certificate SHA-256, and 1-tap deep link `pharos-suite://app/arca`).<br><br>Standalone downloads directly from each app's GitHub Releases always remain available and fully supported — `PharosSuite` is optional.<br><br><a href="https://github.com/team-ph4r0s/PharosSuite/releases/latest/download/app-suite-standard-release.apk"><img src="https://img.shields.io/badge/PharosSuite_APK-0F4C81?style=flat-square" alt="PharosSuite APK"></a> <a href="https://github.com/team-ph4r0s/PharosSuite/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> |

### Live workflow demos (GIF)

Screen recordings of core Pharos Suite workflows.

<div align="center">

<table>
  <tr>
    <td align="center" width="250"><img src="docs/screenshots/demo-suite-hub.gif" width="220" alt="PharosSuite hub, offline updates, and Arca catalog card"><br><sub><strong>PharosSuite</strong><br>Hub, offline updates, and Arca catalog card</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-contacts-notes.gif" width="220" alt="PharosContacts transfer, settings, and handoff to PharosNotes"><br><sub><strong>PharosContacts &amp; PharosNotes</strong><br>Transfer/settings and notes handoff</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-notes-voice.gif" width="220" alt="PharosNotes settings, dark and light themes, voice memo, and Arca"><br><sub><strong>PharosNotes</strong><br>Settings, dark/light themes, voice memo, and Arca</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="250"><img src="docs/screenshots/demo-files-cipher.gif" width="220" alt="PharosFiles encrypted .phvault cipher selection"><br><sub><strong>PharosFiles</strong><br>Encrypted <code>.phvault</code> cipher selection: <code>AES-256-GCM</code>, Kuznyechik, Cascade</sub></td>
    <td align="center" width="250"><img src="docs/screenshots/demo-messages-arca.gif" width="220" alt="PharosMessages Arca-only MMS isolation and isolatedProcess fallback"><br><sub><strong>PharosMessages</strong><br>Arca-only MMS isolation and <code>isolatedProcess</code> fallback</sub></td>
  </tr>
</table>

</div>

#### Key screens

<div align="center">

<table>
  <tr>
    <td align="center" width="265"><img src="docs/screenshots/suite-catalog.png" width="240" alt="PharosSuite app catalog and Arca"><br><sub><strong>PharosSuite</strong><br>Suite catalog and Arca card</sub></td>
    <td align="center" width="265"><img src="docs/screenshots/files-cipher-selector.png" width="240" alt="PharosFiles .phvault cipher selector"><br><sub><strong>PharosFiles</strong><br><code>.phvault</code> cipher selector</sub></td>
    <td align="center" width="265"><img src="docs/screenshots/messages-arca-settings.png" width="240" alt="PharosMessages Arca-only MMS settings"><br><sub><strong>PharosMessages</strong><br>Arca and <code>isolatedProcess</code> settings</sub></td>
  </tr>
</table>

</div>

### Applications

#### <img src="docs/assets/icons/contacts.png" width="26" height="26" alt="PharosContacts"> PharosContacts (`:app-contacts` · `#1D5BD6`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/contacts-light.png" width="180" alt="PharosContacts (light theme)"> | Search across names, phone numbers, notes, and tags with RU/EN transliteration; duplicate clustering; data hygiene queue; idempotent birthday calendar sync; UTF-8 vCard import/export; QR contact sharing; SIM import; trash and undo; favorites and quick-contact widgets; encrypted vault (`PHAR02` / `ATEL01`); "Create note" interop action targeting `PharosNotes`.<br><br><a href="https://github.com/team-ph4r0s/PharosContacts/releases/latest/download/app-contacts-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-1D5BD6?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosContacts/releases/latest/download/app-contacts-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosContacts/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosContacts"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/dialer.png" width="26" height="26" alt="PharosDialer"> PharosDialer (`:app-dialer` · `#0B7550`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/dialer-keypad.png" width="180" alt="PharosDialer (T9 keypad)"> | Cyrillic/Latin T9 keypad; speed dial; call history; default dialer support and call screening (`PharosCallScreeningService`); blocklist; in-call UI; encrypted recording store; 10-second recording diagnostics; 3-tier call recording (off by default: standard Android audio sources, OEM/system/root path when explicitly enabled, speakerphone / manual SAF import fallback); "Create note" interop action targeting `PharosNotes`. Unbypassable legal consent notice gates rules (atomic confirmation), manual recording, and diagnostics: recording without consent may be illegal and proceeds strictly at the user's own risk.<br><br><a href="https://github.com/team-ph4r0s/PharosDialer/releases/latest/download/app-dialer-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-0B7550?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosDialer/releases/latest/download/app-dialer-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosDialer/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosDialer"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/messages.png" width="26" height="26" alt="PharosMessages"> PharosMessages (`:app-messages` · `#2563EB`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/messages-spam.png" width="180" alt="PharosMessages (spam and quarantine)"> | Default SMS/MMS client (includes `ROLE_SMS` exclusivity notice): conversation threads with **live incoming SMS observation** (`ContentObserver`), contact name resolution, and **`+7` / `8` number deduplication**; compose and send, blocked messages view, and configurable spam filter; RU/EN OTP verification code extractor with false-positive filtering; offline URL safety inspector (zero network calls, zero DNS lookups); GSM-7 / UCS-2 encoding and segment calculator; "Create note" interop action targeting `PharosNotes`.<br><br>**Arca-only safe MMS opening (ON by default):** attachments are staged in `cacheDir/mms_handoff/` (5-minute auto-wipe) only after preflight `org.arca.viewer` signature verification and handed off to Arca with no untrusted decoding in the main process. **Arca must be installed** (via `PharosSuite` or GitHub Releases) when this mode is enabled, and an **Arca verification banner** is displayed in the inbox if Arca is missing or carries an unofficial signature. Disabling Arca-only mode routes attachments to the optional `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`) for basic magic-byte/script/macro/MIME/bidi inspection, EXIF-stripped PNG re-encode (`<= 768 px / 512 KiB`), and blocking of dangerous or unsupported Office/PDF/ZIP files.<br><br><a href="https://github.com/team-ph4r0s/PharosMessages/releases/latest/download/app-messages-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-2563EB?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosMessages/releases/latest/download/app-messages-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosMessages/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosMessages"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/calendar.png" width="26" height="26" alt="PharosCalendar"> PharosCalendar (`:app-calendar` · `#0B7A8C`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/calendar-month.png" width="180" alt="PharosCalendar (month view)"> | Agenda, month, time grid, and year heatmap views; RFC 5545 (`.ics`) codec; recurrence engine; RU/EN natural-language quick entry; free-slot finder; reminders; agenda and compact month widgets; "Create note" interop action targeting `PharosNotes`.<br><br><a href="https://github.com/team-ph4r0s/PharosCalendar/releases/latest/download/app-calendar-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-0B7A8C?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar/releases/latest/download/app-calendar-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosCalendar"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/notes.png" width="26" height="26" alt="PharosNotes"> PharosNotes (`:app-notes` · `#9C580C`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/notes-dark.png" width="180" alt="PharosNotes (dark theme)"> | Room FTS4 (`UNICODE61`) full-text search; **Easy Notes-level usability** (quick creation, interactive checklists on cards, paper styles, font presets, vector badges, drag-and-drop reordering, built-in reminders, and home widgets); Markdown blocks, tables, and templates; wikilinks with backlinks and graph view; **configurable colored graph links** (Auto, By Tag, By Notebook, and Direction modes, 7 color presets, and custom edge relation labels); **cross-app "Create note" target** from `PharosContacts`, `PharosDialer`, `PharosMessages`, and `PharosCalendar` with pre-filled context and tags; revision history; sketch canvas, **inline voice memos** (48-bar interactive waveform scrubber with tap/drag seek, `1× / 1.5× / 2×` speed, live amplitude capture, locked-note attachment guards, and legal consent notice), and attachments (**Arca-only safe opening ON by default** for non-voice file attachments; voice memos remain inline; Arca must be installed and unofficial signatures trigger a warning); encrypted locked notes with **plaintext and tag scrubbing** in domain models; hardened export to Markdown (YAML frontmatter), plain text, self-contained HTML5 (zero JS, zero external resources), ZIP, and A4 PDF.<br><br><a href="https://github.com/team-ph4r0s/PharosNotes/releases/latest/download/app-notes-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-9C580C?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosNotes/releases/latest/download/app-notes-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosNotes/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosNotes"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/clock.png" width="26" height="26" alt="PharosClock"> PharosClock (`:app-clock` · `#3B4FD8`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/clock-alarms.png" width="180" alt="PharosClock (alarms)"> | Alarms (repeat schedule, crescendo, dismiss task, boot reschedule); world clock; timers; stopwatch.<br><br><a href="https://github.com/team-ph4r0s/PharosClock/releases/latest/download/app-clock-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-3B4FD8?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosClock/releases/latest/download/app-clock-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-334155?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosClock/releases"><img src="https://img.shields.io/badge/All_Releases-475569?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosClock"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

#### <img src="docs/assets/icons/files.png" width="26" height="26" alt="PharosFiles"> PharosFiles (`:app-files` · `#334155`)

| Screenshot | Capabilities & Downloads |
| :---: | :--- |
| <img src="docs/screenshots/files-browse.png" width="180" alt="PharosFiles (browser)"> | Local file manager: **Recents hub with categories and storage usage bar**, **30-day Trash bin**, **cancellable transfer queue**, multi-tab browsing, SD/OTG volumes, search, and sort; optional all-files access (`MANAGE_EXTERNAL_STORAGE` — **strictly in `PharosFiles` only**, with full Android SAF fallback). **Cryptomator-style live encrypted directory vaults** (`PHRK02`, biometric unlock, auto-lock) exposed via an opt-in Android **`DocumentsProvider`** with zero plaintext temp files on disk; ZIP and TAR archives with path-traversal protection; encrypted `.phvault` containers with cipher selection (`AES-256-GCM` `PHAR02`, **GOST R 34.12-2015 «Кузнечик»** `PHAR03`, **Cascade `AES-256-GCM + Кузнечик`** `PHAR03`); SHA-256 and SHA-512 checksums; **Arca-only safe opening ON by default** for documents and attachments (requires `org.arca.viewer` with pinned signature check). The `standard` edition adds **SFTP, FTPS (`TLSv1.2+` / `PBSZ 0` / `PROT P`), FTP (explicit risk warning), WebDAV, and SMB (mandatory signing, SMB3 encryption on by default)** clients, **SSH key management**, Keystore-only secret storage (no edit pre-fill), and **TOFU host key verification**; the `offline` edition omits all remote networking code at compile time.<br><br><a href="https://github.com/team-ph4r0s/PharosFiles/releases/latest/download/app-files-standard-release.apk"><img src="https://img.shields.io/badge/Standard_APK-334155?style=flat-square" alt="Standard APK"></a> <a href="https://github.com/team-ph4r0s/PharosFiles/releases/latest/download/app-files-offline-release.apk"><img src="https://img.shields.io/badge/Offline_APK-475569?style=flat-square" alt="Offline APK"></a> <a href="https://github.com/team-ph4r0s/PharosFiles/releases"><img src="https://img.shields.io/badge/All_Releases-64748B?style=flat-square" alt="All Releases"></a> <a href="docs/EDITIONS.md"><img src="https://img.shields.io/badge/Standard_vs_Offline-64748B?style=flat-square" alt="Standard vs Offline"></a> <a href="https://github.com/team-ph4r0s/PharosFiles"><img src="https://img.shields.io/badge/Standalone_Repo-1E293B?style=flat-square" alt="Standalone Repo"></a> |

### Editions: Standard vs Offline

See [docs/EDITIONS.md](docs/EDITIONS.md) for the full manifest, dependency, and source-set comparison.

| Edition | Permissions & Contents | Intended Use |
| --- | --- | --- |
| `offline` | **`0` active network permissions** (no `INTERNET`, no `ACCESS_NETWORK_STATE`), no `USE_EXACT_ALARM`; optional `MANAGE_EXTERNAL_STORAGE` strictly in `PharosFiles` only (Android SAF fallback); `PharosFiles` remote clients, E2EE sync, and release checker are excluded | Strictly local operation, F-Droid, air-gapped devices |
| `standard` | `INTERNET` and `ACCESS_NETWORK_STATE` for opt-in actions only (disabled by default); no `USE_EXACT_ALARM`; optional `MANAGE_EXTERNAL_STORAGE` strictly in `PharosFiles` only | E2EE sync, zero-PII release checks, local Network Audit Log, and remote protocols in `PharosFiles` |

Security hardening applies across all **13 modules**: `android:allowBackup="false"` (`8/8`), `android:usesCleartextTraffic="false"` (`8/8`), full cloud-backup and device-transfer exclusions (`data_extraction_rules.xml`), and `PharosPrivacyShield` (`FLAG_SECURE`) on main windows and sensitive dialogs.

### End-to-end encrypted sync

Payloads are encrypted on-device before upload using the streaming `PHAR02` (`AES-256-GCM`) envelope, with read compatibility for legacy `ATEL01` vaults. In `PharosFiles`, `.phvault` archives also support `PHAR03` and live directory vaults use `PHRK02` with `AES-256-GCM`, GOST R 34.12-2015 «Кузнечик» (Kuznyechik), and Cascade `AES-256-GCM + Кузнечик`. Remote storage sees ciphertext only.

| Provider | Mode | Notes |
| --- | --- | --- |
| Google Drive | `appDataFolder` | OAuth 2.0 PKCE without Google Play Services |
| Yandex Disk | `app:/` and WebDAV | OAuth 2.0 PKCE (`cloud_api:disk.app_folder`) or WebDAV app password |
| Nextcloud / WebDAV | Custom endpoint | Self-hosted server, TLS required, configurable remote folder |
| Proton Drive | SAF Bridge | Export/import `.phvault` containers through Android Storage Access Framework |

### Update checks & cross-app interop

- **Zero-PII update checker** (`standard` only): queries the public GitHub Releases API without device or account identifiers. Configurable interval: every `7`, `14`, `21`, or `30` days, manual only, or disabled. Disabled at build time in `offline`, while updates can still be installed through the optional **`PharosSuite`** app.
- **Verified updates via `PharosSuite`** (`standard`): downloads `SHA256SUMS.txt` and APKs from allowlisted GitHub hosts and enforces SHA-256 checksum, pinned signing certificate, and no-`INTERNET` checks for `offline` editions before starting `PackageInstaller.Session`. Standalone downloads from each app's GitHub Releases always remain available.
- **Cross-app interop** (`:core:interop`): suite deep links (`PharosDeepLink` / `PharosInteropRouter`), the `PharosSuiteApps` registry (including `pharos-suite://`), the signature-pinned **`ArcaSafeOpener`** bridge targeting **[Arca](https://github.com/team-ph4r0s/arca)** (`org.arca.viewer`: Safe Rust parsers, ephemeral 0-import Wasm sandbox, Android `isolatedProcess` Wall 0, 0 permissions, offline-only; separate pinned signing certificate SHA-256 and `pharos-suite://app/arca`), and the unified `PHSTE1` suite backup format wrapped inside a `PHAR02` encrypted vault.

### Building (13 Gradle modules / 8 apps / 15 APKs)

Requirements: JDK 17+, Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`), Gradle Wrapper.

```bash
./gradlew assembleOfflineRelease
./gradlew assembleStandardRelease
./gradlew testDebugUnitTest
./gradlew lintDebug
```

Current release version: **`v2.2.0`** (`versionCode 4`, `versionName 2.2.0`). Signed R8 release APK sizes (`15` APKs): **`offline` (7 APKs) — `17.74 MB`**, **`standard` (7 core APKs) — `19.55 MB`**, **`PharosSuite` (1 APK) — `2.47 MB`** (grand total 15 APKs — **`39.75 MB`**). Full checksums are published in each release's `SHA256SUMS.txt`. Release signing reads environment variables only (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Never commit keystores, private keys, or passwords. Public OAuth Client ID setup is documented in [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md).

### Documentation

- [docs/EDITIONS.md](docs/EDITIONS.md) — `standard` vs `offline` permissions, excluded components, and verification.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — monorepo module layout (`:core:*` and `:app-*`).
- [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md) — OAuth 2.0 PKCE setup for Google Drive and Yandex Disk.
- [SECURITY_AUDIT.md](SECURITY_AUDIT.md) — vault envelope, AAD, backup exclusions, and threat boundaries.
- [PRIVACY_POLICY.md](PRIVACY_POLICY.md) — `offline` vs `standard` permissions and data handling.
- [CONTRIBUTING.md](CONTRIBUTING.md) — contribution workflow and coding conventions.
- [CHANGELOG.md](CHANGELOG.md) — release history.

### License, attribution (GPL-3.0 §7(b)) & support

Licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms (Appropriate Legal Notices)** — see [LICENSE](LICENSE) and [NOTICE](NOTICE).

Anyone distributing modified versions, forks, or derivative works must retain:
- copyright notices and the GPL-3.0-or-later license text;
- the original repository URL: `https://github.com/team-ph4r0s/PharosSuite` (formerly `AtelierContacts`);
- attribution to Pharos Team: two GitHub organization accounts (`@team-ph4r0s`, `@ph4r0s-team`) and three developers (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`);
- the support link: `https://app.lava.top/pharosteam` (strictly voluntary for end users; see [NOTICE](NOTICE)).

These notices must remain preserved in source code, README, and each application's About screen (Appropriate Legal Notices).

<a href="#русская-версия"><img src="https://img.shields.io/badge/Русская%20версия-2E7D6F?style=for-the-badge" alt="Русская версия"></a>
