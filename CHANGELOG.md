# Changelog

All notable changes to the **Pharos Suite** ([`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite)) are documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.1.0] - Unreleased

In-progress minor release expanding the [Pharos Suite](https://github.com/team-ph4r0s/PharosSuite) monorepo to **13 Gradle modules** (5 shared `:core:*` libraries + 8 Android applications, **15 APKs**: 8 `standard` + 7 `offline`; final signed R8 APK sizes pending release verification). See [docs/EDITIONS.md](docs/EDITIONS.md) for the updated edition and verification model.

### Added

- **Optional hub & verified updater app — PharosSuite** (`:app-suite`, `team.pharos.suite`, `BEACON` accent `#0F4C81`, `standard` only, `versionCode 3`, `versionName 2.1.0`): unified catalog, installed-edition inspector, changelog browser, and verified GitHub Releases installer for all 7 core apps and itself. Allows updating both `standard` and `offline` apps without granting `INTERNET` to `offline` editions. Standalone APK downloads from each app's GitHub Releases remain fully supported.
- **Verified download & install pipeline (`:app-suite`)**:
  - `SuiteDownloadClient`: HTTPS-only `GET` with `instanceFollowRedirects = false`, manual hop validation (`MAX_REDIRECT_HOPS = 3`), initial hop restricted to `/team-ph4r0s/<repo>/releases/download/<tag>/<file>` on `github.com`, redirects restricted to `github.com`, `objects.githubusercontent.com`, and `release-assets.githubusercontent.com`, bounded sizes (`64 KiB` checksums / `64 MiB` APK), canonicalized temp storage, and `SUITE_UPDATER` entries in `NetworkAuditLogger`.
  - `Sha256SumsParser`: strict UTF-8 decoding (`CodingErrorAction.REPORT`), `64 KiB` cap, strict `<64-hex>  <safe-filename>` grammar, duplicate rejection, and constant-time comparison (`MessageDigest.isEqual`).
  - `ApkIntegrityVerifier`: constant-time SHA-256 verification against `SHA256SUMS.txt`, single-signer pinned certificate check (`OFFICIAL_CERT_SHA256`), exact `packageName` match, non-downgrade `versionCode` check, and explicit `OFFLINE_HAS_INTERNET` rejection for `offline` APKs.
  - `SuitePackageInstaller` & non-exported `SuiteInstallResultReceiver`: streams verified APKs into `PackageInstaller.Session` (`MODE_FULL_INSTALL`, `fsync`), binds each session to a 128-bit `SecureRandom` nonce validated in constant time, verifies confirmation intents (`component` or `CONFIRM_INSTALL` / `CONFIRM_PERMISSIONS` with `package`/`session` schemes), and deletes temp APKs on completion, cancellation, or error.
- **Release metadata cache & background worker (`:app-suite`)**: `SuiteUpdateRepository` (`release_cache.json`, `512 KiB` cap, max 3 concurrent requests) and `SuiteBackgroundUpdateWorker` (`pharos_suite_update_check`).
- **`:core:interop` hub registration**: added `PharosSuiteApps.SUITE`, `PharosSuiteApps.hub`, and `PharosSuiteApps.allWithHub` (`pharos-suite` scheme).
- **`:core:design` accent**: added `PharosAppAccent.BEACON` (`#0F4C81` light / `#60A5FA` dark).
- **`:core:sync` release-list API**: added `GitHubReleaseUpdateChecker.fetchRecentReleases(limit)`, `GitHubReleaseParser.parseReleaseList(...)`, `ReleaseListOutcome`, `GitHubReleaseAsset`, `MAX_RELEASE_LIST_JSON_BYTES` (`512 KiB`), and `MAX_ASSET_BYTES` (`64 MiB`).

### Changed

- **Monorepo module layout & documentation**: updated `README.md`, `docs/EDITIONS.md`, `docs/ARCHITECTURE.md`, and `PRIVACY_POLICY.md` for 13 Gradle modules / 8 apps / 15 APKs and the `PharosSuite` hub/updater workflow.

### Security

- **`:app-suite` manifest & transport isolation**: zero permissions in `app-suite/src/main/AndroidManifest.xml`, `usesCleartextTraffic="false"` with system-CA-only `network_security_config.xml`, and `INTERNET` / `ACCESS_NETWORK_STATE` / `REQUEST_INSTALL_PACKAGES` / `POST_NOTIFICATIONS` isolated strictly to `app-suite/src/standard/AndroidManifest.xml`.
- **Fail-closed APK verification**: rejects hash mismatches, multi-signer APKs, unpinned certificates, version downgrades, and any `offline` APK declaring `android.permission.INTERNET` before opening an install session.

## [2.0.0] - 2026-12-26

Major release expanding the [Pharos Suite](https://github.com/team-ph4r0s/PharosSuite) monorepo to **12 Gradle modules** (7 standalone Android apps + 5 shared core libraries, `versionCode 2`, `versionName 2.0.0`, `minSdk 26`, `targetSdk 36`, 14 signed R8 release APKs: 7 `standard` + 7 `offline`). See [docs/EDITIONS.md](docs/EDITIONS.md) for the full `standard` vs `offline` comparison.

Built and maintained by **Pharos Team** — `@Johnny-Wickky`, `@bezpaniki-arch`, and `@ghostoftheeleven` (org accounts: `@team-ph4r0s`, `@ph4r0s-team`).

### Added

- **Seventh standalone app — PharosMessages** (`:app-messages`, `team.pharos.messages`, Blue `#2563EB`): local SMS/MMS default client with conversation list, thread composer, configurable on-device spam filter and quarantine (`SpamFilterEngine`), RU/EN OTP extraction (`OtpExtractor`), offline link safety inspection with zero network or DNS requests (`LinkSafetyInspector`), GSM-7/UCS-2 segment counting, and redacted lock-screen notification previews.
- **Colored graph links in PharosNotes** (`:app-notes`): configurable link coloring modes (Auto, by tag, by notebook, direction) with 7 color presets and custom edge labels in the note graph view.
- **Cross-app `CreateNote` integration** (`:core:interop`): direct "Create note" actions from `PharosContacts`, `PharosDialer`, `PharosMessages`, and `PharosCalendar` opening `PharosNotes` with contextual tags and content via validated deep links.
- **Remote file protocols in PharosFiles** (`:app-files`, `standard` edition only): SFTP, FTPS, FTP, WebDAV, and SMB clients with SSH key management and TOFU host key verification. `jsch`, `smbj`, and `bcprov` are isolated to `standardImplementation` and excluded completely from `offline` APKs.
- **Zero-PII GitHub Releases update checker** (`:core:sync`, `standard` edition only): opt-in `GitHubReleaseUpdateChecker` querying `api.github.com` over HTTPS `GET` with redirects disabled, static headers, and no device or account identifiers; configurable interval (`7`, `14`, `21`, or `30` days), manual check, or off. Omitted from `offline` builds.
- **Editions reference**: added [docs/EDITIONS.md](docs/EDITIONS.md) documenting permissions, dependencies, update checking, and APK verification for `standard` and `offline` builds.
- **Repository & release metadata**: consolidated canonical repository URL to [`https://github.com/team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite) with consistent 3-developer team attribution (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`; org accounts `@team-ph4r0s`, `@ph4r0s-team`).

### Changed

- **Smooth 120Hz navigation & overlays** (`:core:design`): introduced `PharosTabContainer` and `PharosOverlayHost` motion transitions tuned for high-refresh-rate displays.
- **Off-main-thread responsiveness**: moved list filtering, note graph computation, and file directory listing off the main thread to prevent UI jank on large datasets.
- **Version bump across all 7 apps**: updated `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, and `PharosFiles` to `versionCode 2` and `versionName 2.0.0`.
- **Network audit persistence** (`:core:sync`): persisted redacted `NetworkAuditLogger` entries via `PersistentNetworkAudit` (`500`-entry ring buffer, no headers, cookies, tokens, or payloads).

### Security

- **`PHAR02` atomic write-after-encrypt** (`:core:crypto`): export paths encrypt into a temporary output/stream and commit only after encryption completes, avoiding partial vault files or truncated plaintext on error; `ATEL01` fallback enforces a 71-byte minimum container length and `64 MiB` cap.
- **`PHSTE1` suite backup bounds** (`:core:interop`): strict UTF-8 decoding, `0..16` module count, `64 MiB` total payload cap, sorted unique `appId`s, constant-time `SHA-256` verification (`MessageDigest.isEqual`), zero trailing bytes, and buffer zeroing on growth and completion.
- **HLC future skew guard** (`:core:sync`): `HybridLogicalClock` rejects remote timestamps skewed more than 24 hours into the future; conflict forks remain non-mutating.
- **OAuth token hygiene** (`:core:sync`): raw OAuth token response byte buffers are wiped after bounded JSON parsing; disconnect and Keystore invalidation cleanly clear stored tokens; aborted SAF writes clean up orphaned temp documents.
- **FTPS & WebDAV hardening** (`:app-files`, `standard` only): fail-closed TLS verification for FTPS; WebDAV strips UTF-8 BOM, disables XXE/external entities, and strips untrusted `Destination` headers; remote passphrases are held in `CharArray` buffers and zeroed after use.
- **`ArchiveEngine` symlink guards** (`:app-files`): pre-canonical symlink checks and canonical destination containment (`resolveSafeDestination`) against Zip-Slip traversal, TAR symlink (`'2'`) and hardlink (`'1'`) rejection, safe staging cleanup on cancel/error, and `1,000`-entry / `64 MiB` bomb limits.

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
