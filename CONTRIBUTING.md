# Contributing / Участие в разработке

**Pharos Suite** is maintained by three developers (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`) under Pharos Team (`@team-ph4r0s`, `@ph4r0s-team`). The repository contains 12 Gradle modules:

- Core: `:core:common`, `:core:design`, `:core:crypto`, `:core:sync`, `:core:interop`
- Apps: `:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`

---

## English

### Prerequisites

- JDK 17+
- Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`)
- Gradle Wrapper (`./gradlew` / `gradlew.bat`)
- Windows PowerShell 5.1+ (for repository audit scripts)

### Build, test, and audit commands

```bash
# Unit tests and lint across modules
./gradlew testDebugUnitTest
./gradlew lintDebug

# Assemble offline and standard flavors
./gradlew assembleOfflineDebug assembleStandardDebug
./gradlew assembleOfflineRelease assembleStandardRelease
```

Run both audit scripts before opening a PR:

```powershell
powershell -ExecutionPolicy Bypass -File ./scripts/audit_i18n_and_manifests.ps1
powershell -ExecutionPolicy Bypass -File ./scripts/audit_zero_ai_and_security.ps1
```

- `audit_i18n_and_manifests.ps1` verifies EN (`values/`) vs RU (`values-ru/`) parity for `strings.xml` and `plurals.xml`, printf format specifiers, duplicate keys, unresolved `R.string.*` / `R.plurals.*` references in `src/main/`, and forbidden permissions (`INTERNET`, `USE_EXACT_ALARM`) in every `src/main/AndroidManifest.xml`.
- `audit_zero_ai_and_security.ps1` checks tracked files and Git history for tracked secret files (`signing/`, `local.properties`, `.env*`, keystores/keys), credential patterns, forbidden `src/main/AndroidManifest.xml` permissions (`INTERNET`, `USE_EXACT_ALARM`, `MANAGE_EXTERNAL_STORAGE`), and repository hygiene.

### Project rules

- **Zero telemetry**: do not add analytics, crash reporters, ad SDKs, Firebase, or Google Play Services.
- **Flavor isolation**: keep `INTERNET` and `ACCESS_NETWORK_STATE` strictly inside `app-*/src/standard/AndroidManifest.xml`.
- **Secrets hygiene**: never commit keystores, `signing/`, `local.properties`, `.env*`, tokens, or OAuth `client_secret` files.
- **OAuth UX**: `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` are build-time values only (see [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md)); never add Client ID entry fields to end-user UI.
- **Input & crypto safety**: validate external inputs (deep links, SMS/MMS/telephony intents, vCard/ICS/Markdown, archives, HTTP responses); zero `CharArray` passphrases and key buffers in `finally`.
- **Accessibility & localization**: follow WCAG 2.1 AA contrast and touch-target sizing, and keep EN/RU strings in parity.
- **Code style**: follow `kotlin.code.style=official`, small focused functions, immutable data structures, and explicit error handling.

### Pull requests & commits

Because three maintainers review all changes, keep each PR small and focused on one issue or feature. Use Conventional Commit prefixes (`feat:`, `fix:`, `refactor:`, `docs:`, `test:`, `chore:`, `perf:`, `ci:`) and confirm that relevant tests and both audit scripts pass before requesting review.

### License & attribution (GPL-3.0 §7(b))

All contributions are licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms**. Forks and derivative works must preserve:

- [LICENSE](LICENSE) and `SPDX-License-Identifier: GPL-3.0-or-later`
- Original repository URL: `https://github.com/team-ph4r0s/PharosSuite`
- Primary organization: `https://github.com/team-ph4r0s`
- Pharos Team accounts: `@team-ph4r0s`, `@ph4r0s-team`
- Developers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`

See [NOTICE](NOTICE) for the voluntary community support link (`https://app.lava.top/pharosteam`).

---

## Русская версия

Репозиторий **Pharos Suite** поддерживают три разработчика (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`) под эгидой Pharos Team (`@team-ph4r0s`, `@ph4r0s-team`). В проекте 12 модулей:

- Ядро: `:core:common`, `:core:design`, `:core:crypto`, `:core:sync`, `:core:interop`
- Приложения: `:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`

Основные правила для PR:

- **Окружение**: JDK 17+, Android SDK 36 (`minSdk 26`), Gradle Wrapper, Windows PowerShell 5.1+.
- **Проверка перед PR**: запустите `./gradlew testDebugUnitTest`, `./gradlew lintDebug` и оба скрипта аудита: `./scripts/audit_i18n_and_manifests.ps1` и `./scripts/audit_zero_ai_and_security.ps1`.
- **Без телеметрии**: запрещены аналитика, краш-репортеры, реклама, Firebase и Google Play Services.
- **Изоляция `offline`**: разрешения `INTERNET` и `ACCESS_NETWORK_STATE` допустимы только в `app-*/src/standard/AndroidManifest.xml`; `USE_EXACT_ALARM` и `MANAGE_EXTERNAL_STORAGE` запрещены во всех `src/main/AndroidManifest.xml`.
- **Секреты и OAuth**: не коммитьте ключи, `signing/`, `local.properties`, `.env*`, токены и `client_secret`. `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` задаются только при сборке.
- **Локализация и доступность**: держите паритет EN/RU (`strings.xml`, `plurals.xml`), соблюдайте контрастность и размеры целей касания WCAG 2.1 AA.
- **Лицензия**: вклад принимается под **GPL-3.0-or-later (Section 7(b))**. Сохраняйте [LICENSE](LICENSE), [NOTICE](NOTICE), ссылку `https://github.com/team-ph4r0s/PharosSuite` и все 5 аккаунтов (`@team-ph4r0s`, `@ph4r0s-team`, `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`).
