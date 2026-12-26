# Contributing / Участие в разработке

Thank you for contributing to **PharosContacts** and the **Pharos Suite** (11 modules: `:core:{common,crypto,design,interop,sync}` and `:app-{contacts,dialer,calendar,notes,clock,files}`).

---

## English

### Prerequisites

- JDK 17+
- Android SDK (`compileSdk 36`, `targetSdk 36`, `minSdk 26`)
- Gradle Wrapper (`./gradlew` / `gradlew.bat`)

### Build, test, and audit commands

```bash
# Unit tests and lint across modules
./gradlew testDebugUnitTest
./gradlew lintDebug

# Assemble offline and standard flavors
./gradlew assembleOfflineDebug assembleStandardDebug
./gradlew assembleOfflineRelease assembleStandardRelease
```

Run the suite-wide i18n, resource reference, and manifest permission audit before opening a PR (Windows PowerShell 5.1+):

```powershell
powershell -ExecutionPolicy Bypass -File scripts\audit_i18n_and_manifests.ps1
```

The audit verifies:

- EN (`values/`) vs RU (`values-ru/`) parity for `strings.xml` and `plurals.xml`
- Matching printf format specifiers and zero duplicate keys
- Zero unresolved `R.string.*` / `R.plurals.*` references in `src/main/**/*.kt`
- Zero `android.permission.INTERNET` and `android.permission.USE_EXACT_ALARM` in every `src/main/AndroidManifest.xml`
- Report-only scan for leftover brand terms in string resources

### Project rules

- **Zero telemetry**: do not add analytics, crash reporters, ad SDKs, Firebase, or Google Play Services.
- **Flavor isolation**: keep `INTERNET` and `ACCESS_NETWORK_STATE` strictly inside `app-*/src/standard/AndroidManifest.xml`.
- **Secrets hygiene**: never commit keystores, `signing/`, `local.properties`, `.env*`, tokens, or OAuth `client_secret` files.
- **OAuth UX**: `PHAROS_GDRIVE_CLIENT_ID` and `PHAROS_YANDEX_CLIENT_ID` are build-time values only (see [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md)); never add Client ID entry fields to end-user UI.
- **Input & crypto safety**: validate external inputs (deep links, vCard/ICS/Markdown, archives, HTTP responses); zero `CharArray` passphrases and key buffers in `finally`.
- **Accessibility & localization**: follow WCAG 2.1 AA contrast and touch-target sizing, and keep EN/RU strings in parity.
- **Style**: follow `kotlin.code.style=official`, small focused functions, immutable data structures, and explicit error handling.

### Pull requests & commits

Use concise Conventional Commit prefixes (`feat:`, `fix:`, `refactor:`, `docs:`, `test:`, `chore:`, `perf:`, `ci:`). Keep each PR focused on one change and confirm unit tests plus `audit_i18n_and_manifests.ps1` pass.

### License & attribution (GPL-3.0 §7(b))

All contributions are licensed under **GPL-3.0-or-later with Section 7(b) Additional Terms**. Forks and derivative works must preserve:

- [LICENSE](LICENSE) and `SPDX-License-Identifier: GPL-3.0-or-later`
- Original repository URL: `https://github.com/team-ph4r0s/AtelierContacts`
- Pharos Team handles: `@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`

See [NOTICE](NOTICE) for the voluntary community support link (`https://app.lava.top/pharosteam`).

---

## Русская версия

Краткие правила для контрибьюторов **Pharos Suite** (`:core:{common,crypto,design,interop,sync}` и `:app-{contacts,dialer,calendar,notes,clock,files}`):

- **Окружение**: JDK 17+, Android SDK 36 (`minSdk 26`), Gradle Wrapper.
- **Проверка перед PR**: запустите `./gradlew testDebugUnitTest`, `./gradlew lintDebug` и аудит ресурсов/манифестов `powershell -ExecutionPolicy Bypass -File scripts\audit_i18n_and_manifests.ps1`.
- **Без телеметрии**: запрещены аналитика, краш-репортеры, реклама, Firebase и Google Play Services.
- **Изоляция `offline`**: разрешения `INTERNET` и `ACCESS_NETWORK_STATE` разрешены только в `app-*/src/standard/AndroidManifest.xml`; `USE_EXACT_ALARM` запрещён во всех `src/main/AndroidManifest.xml`.
- **Секреты и OAuth**: не коммитьте ключи, `signing/`, `local.properties`, токены и `client_secret`. `PHAROS_GDRIVE_CLIENT_ID` и `PHAROS_YANDEX_CLIENT_ID` задаются только при сборке.
- **Локализация и доступность**: держите строгий паритет EN/RU (`strings.xml`, `plurals.xml`), соблюдайте контрастность и размеры целей касания WCAG 2.1 AA.
- **Лицензия**: вклад принимается под **GPL-3.0-or-later (Section 7(b))**. Сохраняйте уведомления из [LICENSE](LICENSE) и [NOTICE](NOTICE), ссылку на репозиторий и всех 5 авторов Pharos Team.
