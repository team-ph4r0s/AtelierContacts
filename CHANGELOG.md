# Changelog

All notable changes to **PharosContacts** and the **Pharos Suite** are documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-26

Initial stable release of the 11-module **Pharos Suite** monorepo by Pharos Team (`@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`).

### Added

- **Six standalone Android applications (`versionName 1.0.0`, `minSdk 26`, `targetSdk 36`)**:
  - **PharosContacts** (`:app-contacts`, `team.pharos.contacts`, Cobalt accent): local-first address book, RU/EN transliteration search, E.164/fuzzy duplicate detection, contact health cleanup, recurring birthday sync markers, UTF-8 vCard import/export, quick/favorites home widgets.
  - **PharosDialer** (`:app-dialer`, `team.pharos.dialer`, Emerald accent): T9 dialer, call log, dual-SIM routing, in-call UI, `tel:` handler, and 3-tier opt-in call recording sealed as encrypted `.phrec` (`PHAR02`) files.
  - **PharosCalendar** (`:app-calendar`, `team.pharos.calendar`, Teal accent): offline events, recurrence, birthday markers, and reminders using user-grantable `SCHEDULE_EXACT_ALARM` (no `USE_EXACT_ALARM`).
  - **PharosNotes** (`:app-notes`, `team.pharos.notes`, Amber accent): plain-text and Markdown notes, callouts, voice memos, and `PHAR02`-locked notes.
  - **PharosClock** (`:app-clock`, `team.pharos.clock`, Indigo accent): alarms, timers, stopwatch, and world clock.
  - **PharosFiles** (`:app-files`, `team.pharos.files`, Slate accent): local file browser and ZIP/TAR/`.phvault` archive inspection with decompression bomb guards (`1,000` entries / `64 MiB` max).
- **Five shared core libraries**:
  - `:core:common`: shared models, normalization, transliteration, T9, duplicate detection, contact health analyzer, SAF helpers, formatters, `SupportLinks`, `PharosStrictMode`.
  - `:core:design`: Material 3 design system (`Mineral Light`, `Deep Harbor Dark`, `AMOLED`, optional dynamic color), 6 per-app accents, adaptive navigation, haptics, legal/support sheet (`PharosAboutSupportSheet`).
  - `:core:crypto`: `PHAR02` streaming chunked `AES-256-GCM` vault (`PharosVaultStream`, PBKDF2-HMAC-SHA256 `600,000` default iterations, per-chunk nonce and AAD, buffer zeroing), legacy `ATEL01` read compatibility (`CryptoVaultEngine`), `KeystoreKeyManager`, `BiometricVaultHelper`, `VaultFileManager`.
  - `:core:interop`: unified `pharos://` and per-app `pharos-*://` deep links with strict URI/path validation (`PharosDeepLinkParser`) and `PHSTE1` unified suite backup codec wrapped inside `PHAR02` (`PharosSuiteBackupCodec`).
  - `:core:sync`: opt-in E2EE sync engine (`SyncEngine`, `PharosSyncWorker`, Room `SyncDatabase`), Hybrid Logical Clock (`HLC`) merging and conflict resolver UI, strict `HostAllowlist` + `PharosHttpClient`, `NetworkAuditLogger`, 1-tap OAuth 2.0 PKCE (`S256`) via Custom Tabs for Google Drive (`drive.appdata`) and Yandex Disk (`cloud_api:disk.app_folder`), WebDAV/Nextcloud (optional RFC 1918/loopback HTTP), and Proton Drive SAF bridge.
- **Distribution flavors**: `offline` (zero `INTERNET` and `ACCESS_NETWORK_STATE` permissions in merged manifests) and `standard` (opt-in E2EE cloud sync permissions isolated to `src/standard/AndroidManifest.xml`).
- **Accessibility & localization**: WCAG 2.1 AA contrast compliance (with `contrastRatio` verification helper), accessible semantics and touch targets, and full EN/RU parity audited by `scripts/audit_i18n_and_manifests.ps1`.
- **R8 release shrinking**: `minifyEnabled true` and `shrinkResources true` across all six app modules with consumer rules in `:core:sync/consumer-rules.pro`. Verified `offline` release unsigned APK sizes: **1.95–2.44 MB** (`app-files` 1.95 MB, `app-clock` 2.13 MB, `app-dialer` 2.30 MB, `app-notes` 2.30 MB, `app-calendar` 2.44 MB, `app-contacts` 2.44 MB).
- **Documentation & legal**: `LICENSE` (GPL-3.0-or-later with Section 7(b) Additional Terms), `NOTICE`, `CONTRIBUTING.md`, `CHANGELOG.md`, `PRIVACY_POLICY.md`, `SECURITY_AUDIT.md`, `docs/ARCHITECTURE.md`, `docs/OAUTH_SETUP.md`, `.github/FUNDING.yml`, and `.github/repository-description.txt`.

### Security & Privacy

- Zero telemetry, zero analytics, zero crash reporting SDKs, zero ads, no Firebase, and no Google Play Services in any module.
- `android:allowBackup="false"` with explicit `dataExtractionRules` and `fullBackupContent` across all six apps.
- No hardcoded secrets or `client_secret` values; build-time public OAuth IDs (`PHAROS_GDRIVE_CLIENT_ID`, `PHAROS_YANDEX_CLIENT_ID`) and environment-only release signing (`SIGNING_*`).
- Strict outbound allowlist (`HostAllowlist`) and redacting `NetworkAuditLogger` (no tokens, passwords, auth headers, or request/response bodies logged).
