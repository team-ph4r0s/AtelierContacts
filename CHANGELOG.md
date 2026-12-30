# Changelog

All notable changes to the **Pharos Suite** ([`team-ph4r0s/PharosSuite`](https://github.com/team-ph4r0s/PharosSuite)) are documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.2.0] - 2026-12-30

Minor release across the **13-module** [Pharos Suite](https://github.com/team-ph4r0s/PharosSuite) monorepo (5 shared `:core:*` libraries + 8 Android applications, `versionCode 4`, `versionName 2.2.0`, `minSdk 26`, `targetSdk 36`, **15 signed R8 release APKs**: 8 `standard` + 7 `offline`). <!-- SIZES_TBD_W40 --> Verified signed APK sizes will be recorded after the release build. See [RELEASE_NOTES_v2.2.0.md](RELEASE_NOTES_v2.2.0.md) and [docs/EDITIONS.md](docs/EDITIONS.md).

### Added

- **Cryptomator-style live encrypted directory vaults (`:core:crypto`, `:app-files`)**:
  - `DirectoryVaultEngine` & `DirectoryVaultRegistry`: sharded ciphertext directory layout (`d/<2-hex>/<62-hex>`), authenticated `vault.pharos.json` metadata with a PBKDF2-HMAC-SHA256 / AES-256-GCM wrapped 64-byte master key (`contentKey || nameKey`) bound via AAD (`vaultId`, `cipherSuite`), encrypted filenames and subdirectory pointers (`.phd`), and `PHRK02` 56-byte streaming file containers (`.phf`) with domain-separated HKDF-SHA256 subkeys supporting `AES-256-GCM`, GOST R 34.12-2015 Kuznyechik, and `AES-256-GCM + Kuznyechik` cascade.
  - `LiveVaultBrowserScreen` & `VaultSessionManager`: live in-place vault browsing, biometric unlock, configurable auto-lock, vault password rotation, and migration from legacy `.phvault` archives.
  - **Zero-plaintext `PharosVaultDocumentsProvider`** (`${applicationId}.vault.documents`, `MANAGE_DOCUMENTS`): opt-in Android system file picker integration streaming reads and writes through `ParcelFileDescriptor.createReliablePipe` with zero plaintext temporary files written to disk; locked vaults never expose filenames, directory listings, sizes, or streams.
- **Google Files-style browsing, storage management & transfers (`:app-files`)**:
  - `FilesRecentsHub`, file category filters, storage breakdown bar, multi-volume `FilesStorageDrawer` (internal storage, SD cards, and USB OTG via `DeviceStorageVolumeProvider`), breadcrumb navigation, and dedicated Network tab (`standard` edition).
  - Optional all-files access (`MANAGE_EXTERNAL_STORAGE`, declared strictly in `:app-files` with full SAF fallback when not granted) and multi-root canonical path containment.
  - Cancellable `FileTransferQueue`, 30-day recoverable Trash (`FilesTrashManager`), multi-select action bar, and `FilesQuickPreviewSheet` with Arca-first safe attachment opening.
- **Live incoming SMS, contact resolution, `+7`/`8` dedup & Arca verification (`:app-messages`)**:
  - Live incoming SMS/MMS updates (`MessagesChangeBus` and live `ContentObserver`s), canonical conversations query with batched contact resolution and caching, `+7`/`8` thread deduplication with merged-thread routing, and clear contact headers without UI jargon.
  - Actionable `ArcaInboxBanner` alerting users when Arca is missing or installed with an unofficial signature.
- **Full Easy Notes parity & richer note workspace (`:app-notes`)**:
  - Quick-create flows, inline card checklists with drag-and-drop reordering, note card color tints, paper styles, font presets, vector badges, built-in scheduled reminders, home screen widgets with deep links, and offline on-device OCR from photos.
  - Upgraded inline voice memo player (interactive waveform scrubber, speed selector, amplitude capture), search term highlights, revision history, safe Markdown/HTML/PDF export, and polished backlinks and interactive note graph.
- **Live observers & daily-use upgrades across companion apps**:
  - **`PharosContacts` (`:app-contacts`)**: live contacts `ContentObserver`, T9 and `+7`/`8` search, fast alphabetic scrubber, unified `TransferHub` (vCard, QR cards, SIM import, encrypted backup; retiring duplicate `VaultBackup` route), and hardened editor, hygiene, trash, and widget flows.
  - **`PharosDialer` (`:app-dialer`)**: live call-log and contacts observers, `+7`/`8` recents grouping, fast T9 dialpad, aligned honest call-recording device tiers, and off-main-thread waveform rendering.
  - **`PharosCalendar` (`:app-calendar`)**: live calendar `ContentObserver`s, RU/EN quick event entry parsing, optimized year heatmap and free-slot finder, hardened DST/RRULE engines, and reliable `.ics` transfer, reminders, and widgets.
  - **`PharosClock` (`:app-clock`)**: interactive world-clock time scrubber, hardened `AlarmScheduler`, polished stopwatch/timer/ringing flows, and reboot recovery.
- **Live locale reactivity & EN/RU pluralization**: runtime locale updates across app screens and Android `plurals.xml` support (including Russian `one`/`few`/`many` forms) across `PharosCalendar`, `PharosClock`, `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosNotes`, `PharosFiles`, and `PharosSuite`.

### Changed

- **Version bump across all 8 apps**: updated `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`, and `PharosSuite` to `versionCode 4` and `versionName 2.2.0`.
- **`:core:design` & `:core:sync` polish**:
  - `:core:design`: added reduced-motion support (`PharosMotion`), split `PharosHelpGuide` into focused `<= 800` LOC modules, replaced all 17 non-mirrored chevrons with RTL-safe `AutoMirrored` icons, cleaned `Modifier` parameters, and removed unused legacy components.
  - `:core:sync`: added typed localized `SyncError` reporting, unified `WebDavPreset` with wipeable `CharArray` credentials, polished `SyncSetupScreen`, `ConflictResolverSheet`, and `NetworkAuditLogScreen`, and retired fragile regex error scrubbers.
- **`PharosSuite` catalog & modular UI cleanup (`:app-suite` & suite-wide)**: refreshed `SuiteCatalog` descriptions for `v2.2.0`, humanized integrity and signature status copy, split large screens into `<= 800` LOC modules across `:app-suite`, `:app-files`, `:app-notes`, `:app-calendar`, `:app-clock`, and `:app-dialer`, purged 435 unused resources, and resolved `DefaultLocale` and `SmallSp` lint warnings.
- **Two-pass live device QA (OnePlus 8 Pro)**: Pass 1 live screenshot and UI-hierarchy review across all 8 apps (light/dark themes, `1.0x` and `1.15x` font scale) uncovered and fixed **21 visual truncation, contrast, spacing, and layout defects** across `PharosSuite`, `PharosFiles`, `PharosMessages`, `PharosNotes`, `PharosCalendar`, `PharosDialer`, and `PharosClock`; Pass 2 re-verified all **21/21** fixes with **0 residual visual defects**, **0 runtime crashes**, clean interop navigation, and verified `FLAG_SECURE` active on all **8/8** apps.

### Security

- **Wave 35 security hardening across all 13 modules**:
  - **Locked-note isolation & export XSS hardening (`:app-notes`)**: locked and encrypted notes scrub plaintext and tags before sync wire serialization and never leak into search, tag lists, wikilinks, backlinks, graph nodes, or editor autocomplete; `NoteExportEngine` sanitizes nested and deeply nested unsafe URIs during Markdown/HTML export while preserving safe links.
  - **Vault provider & preview memory hygiene (`:app-files`)**: `PharosVaultDocumentsProvider` fails closed on unexposed or locked roots and clears cancellation listeners; bounded in-memory preview streams zero backing buffers on resize and wipe; expired external handoff files are swept automatically while skipping symlinks; `MANAGE_EXTERNAL_STORAGE` remains strictly isolated to `:app-files` (enforced by automated manifest checks).
  - **Arca preflight & untrusted byte isolation (`:app-messages`)**: `MessagesViewModel` verifies Arca presence and pinned signing certificate before staging untrusted MMS attachment bytes; `ArcaInboxBanner` alerts users if Arca is missing or installed with an unofficial signature.
  - **`PharosSuite` download, URL & installer hardening (`:app-suite`)**: download, redirect, and UI URL validators strictly pin `team-ph4r0s` GitHub paths; `SuiteDownloadClient` rejects malformed expected SHA-256 digests; `SuitePackageInstaller` and `SuiteInstallResultReceiver` enforce canonical cache containment and strict 128-bit session nonces; `ApkIntegrityVerifier` rejects `versionCode <= 0` and any `offline` APK declaring `INTERNET` or `ACCESS_NETWORK_STATE`.
  - **OAuth PKCE & secret redaction (`:core:sync`, `:core:design`, app controllers)**: `PharosOAuthManager` enforces RFC 8252 loopback/custom-scheme callbacks and state binding; `SyncError` and sync controllers across `PharosContacts`, `PharosDialer`, `PharosMessages`, and `PharosNotes` redact OAuth tokens, bare userinfo, file paths, URIs, and passphrases without exposing raw exception strings to UI; `PharosAboutSupportSheet` external URL guard permits only official HTTPS links and blocks cleartext or hostile URIs.
  - **Window privacy & recording/notification safety**: `PharosPrivacyShield` (`FLAG_SECURE`) enforced on separate Compose passphrase, vault, archive, backup, remote-connection, and SSH-key dialog windows across the suite; `CallRecordingForegroundService` (`:app-dialer`) sanitizes call labels, redacts lock-screen `publicVersion` notifications, and sweeps orphaned temp export files without following symlinks; `allowBackup="false"`, `usesCleartextTraffic="false"`, and `<device-transfer>` exclusions remain enforced across all **8/8** apps, with zero network permissions in all `offline` builds.
  - License & attribution: GPL-3.0-or-later with Section 7(b) Additional Terms (`team-ph4r0s/PharosSuite`; `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`; `@team-ph4r0s`, `@ph4r0s-team`; voluntary support `https://app.lava.top/pharosteam`).

## [2.1.0] - 2026-12-27

Minor release expanding the [Pharos Suite](https://github.com/team-ph4r0s/PharosSuite) monorepo to **13 Gradle modules** (5 shared `:core:*` libraries + 8 Android applications, **15 signed R8 APKs**: `offline` 7 APKs `16.81 MB`, `standard` 7 core APKs `18.61 MB`, `PharosSuite` hub `2.52 MB`; total `37.94 MB`). See [docs/EDITIONS.md](docs/EDITIONS.md) for the updated edition and verification model.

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
- **`:core:sync` release-list API & secret redaction**: added `GitHubReleaseUpdateChecker.fetchRecentReleases(limit)`, `GitHubReleaseParser.parseReleaseList(...)`, `ReleaseListOutcome`, `GitHubReleaseAsset`, `MAX_RELEASE_LIST_JSON_BYTES` (`512 KiB`), `MAX_ASSET_BYTES` (`64 MiB`), and centralized `redactSensitiveUrlAndText` helper in `PersistentNetworkAudit.kt`.
- **Encrypted archive cipher selection (`:core:crypto`, `:app-files`)**: introduced the `PHAR03` 61-byte streaming container format (`VaultCipherSuite`, `KuznyechikEngine`) alongside `PHAR02` (`v2.0.0` compatible):
  - **`AES-256-GCM`** (`0x01`, compatible with `PHAR02`);
  - **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`0x02`, pure-Kotlin 256-bit block cipher in CTR mode with Encrypt-then-MAC `HMAC-SHA256`, verified against **RFC 7801 Section 5** test vectors);
  - **Cascade `AES-256-GCM + Кузнечик`** (`0x03`, independent HKDF-SHA256 keys per layer and role; inner HMAC verified before inner CTR decryption).
- **Inline voice memos in `PharosNotes` (`:app-notes`)**: 48-bar interactive waveform scrubber (`DEFAULT_WAVEFORM_BAR_COUNT = 48`, tap + drag precise seek), `1× / 1.5× / 2×` playback speed (`VoiceMemoPlayer.SUPPORTED_PLAYBACK_SPEEDS`), live recording amplitude capture (`AmplitudeCaptureBuffer`), and locked-note attachment guards stopping playback/access on locked notes.
- **Call & voice recording legal consent disclaimers (`:app-dialer`, `:app-notes`)**: unbypassable explicit consent notices across `PharosDialer` (gating recording rules with atomic consent + mode update, manual recording, and the 10-second diagnostic probe in `RecordingDiagnosticScreen`) and `PharosNotes`, stating that recording without consent/notice may be illegal depending on local laws and proceeds strictly at the user's own risk and responsibility.
- **Arca viewer integration (Wave 9–10, `team-ph4r0s/arca`, `org.arca.viewer`)**:
  - **`PharosSuite` catalog entry (`SuiteCatalog.ARCA`)**: offline-only viewer with 0 permissions, `.apk.sha256` checksum verification, separate pinned signing certificate SHA-256 (`3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`), and 1-tap deep link `pharos-suite://app/arca`.
  - **Signature-pinned bridge (`:core:interop`, `ArcaSafeOpener`)**: explicit `ACTION_SEND` handoff for `content://` URIs only (with `ClipData` and `FLAG_GRANT_READ_URI_PERMISSION`, never `createChooser`), constant-time single-signer check against Arca's pinned certificate, and fallback deep link to `pharos-suite://app/arca` or GitHub Releases.
  - **Arca-only safe opening (ON by default)** across **`PharosMessages`** (all MMS attachments staged in `cacheDir/mms_handoff/` with 5-min auto-wipe, 32 MiB cap, `ROLE_SMS` exclusivity notice, and zero untrusted decoding in the main process), **`PharosFiles`**, and **`PharosNotes`** (non-voice file attachments; voice memos remain inline). Explicitly requires Arca to be installed and warns on unofficial signatures.
- **Optional `PharosMessages` guest attachment fallback (`GuestAttachmentSandboxService`, `GuestPayloadAnalyzer`, `GuestAttachmentInspector`)**: when Arca-only mode is disabled, inspects MMS attachments (`<= 16 MiB`) inside `android:isolatedProcess="true"` / `exported="false"` (magic bytes, scripts/macros, ZIP/APK/OOXML entry names, PDF active triggers, filename bidi/zero-width/double-extension spoofing, MIME/extension mismatches), re-encodes safe rasters (`PNG`/`JPEG`/`GIF`/`WEBP`) to fresh EXIF-stripped PNG (`<= 768 px / 512 KiB`), and blocks dangerous or unsupported Office/PDF/ZIP files.

### Changed

- **Compact launcher labels (`P*`)**: set `android:label="@string/launcher_name"` on `.MainActivity` across all 8 apps (`PSuite`, `PContacts`, `PDialer`, `PMessages`, `PCalendar`, `PNotes`, `PClock`, `PFiles`) so launcher icons do not truncate, while keeping full `Pharos*` names inside each app.
- **Version bump across all 8 apps**: updated `PharosContacts`, `PharosDialer`, `PharosMessages`, `PharosCalendar`, `PharosNotes`, `PharosClock`, `PharosFiles`, and `PharosSuite` to `versionCode 3` and `versionName 2.1.0`.
- **PharosSuite UI polish (`:app-suite`)**: expanded app card summaries in `CatalogScreen` from `2` to `3` lines (`4` at large font scale) to prevent ellipsis truncation, and shortened Russian comparison-table row labels in `SuiteHelpGuideScreen` (`E2EE-синк`, `Копии`) to avoid mid-word wrapping.
- **Monorepo module layout & documentation**: updated `README.md`, `docs/EDITIONS.md`, `docs/ARCHITECTURE.md`, `PRIVACY_POLICY.md`, `SECURITY_AUDIT.md`, and added bilingual `RELEASE_NOTES_v2.1.0.md` for 13 Gradle modules / 8 apps / 15 APKs and the `PharosSuite` hub/updater workflow.

### Security

- **`:app-suite` manifest & transport isolation**: zero permissions in `app-suite/src/main/AndroidManifest.xml`, `usesCleartextTraffic="false"` with system-CA-only `network_security_config.xml`, and `INTERNET` / `ACCESS_NETWORK_STATE` / `REQUEST_INSTALL_PACKAGES` / `POST_NOTIFICATIONS` isolated strictly to `app-suite/src/standard/AndroidManifest.xml`.
- **Fail-closed APK verification**: rejects hash mismatches, multi-signer APKs, unpinned certificates, version downgrades, and any `offline` APK declaring `android.permission.INTERNET` before opening an install session.
- **Wave 4–5 IPC & privacy hardening**:
  - `PharosPrivacyShield` (`:core:design`): walks the full `view.parent` chain to protect nested Compose `DialogWindowProvider` windows and tracks pre-existing `FLAG_SECURE` state so `release` never clears externally applied flags.
  - `AlarmRingingActivity` (`:app-clock`): enables `PharosPrivacyShield` according to `screenProtectionEnabled` over the lock screen.
  - `PharosDeepLinkParser` & `PharosInteropRouter` (`:core:interop`): rejects/strips C0/C1 ISO controls (`U+0000..U+001F`, `U+007F..U+009F`), Unicode bidi marks/overrides/isolates (`U+061C`, `U+200E..U+200F`, `U+202A..U+202E`, `U+2066..U+2069`), zero-width chars (`U+200B..U+200D`, `U+FEFF`), and line/paragraph separators (`U+2028..U+2029`); strips MMI/USSD/DTMF characters (`*`, `#`, `,`, `;`) from dialable phone deep links and dial fallbacks; sanitizes and bounds SMS parameters prior to both primary dispatch and `smsto:` fallback.
  - `MainActivity` (`:app-dialer`): reuses `PharosDeepLinkParser.isUnsafeControlOrBidiChar`, caps `sanitizePhoneFilter` at `128` characters, and strips MMI/USSD/DTMF characters on `pharos://dialer/dial` and `tel:` intents.
  - `ContactActionsHelper.copyToClipboard` (`:app-contacts`): sets `ClipDescription.EXTRA_IS_SENSITIVE = true` on API 33+ for copied contact fields and vCard QR payloads.
  - `CallNotificationManager` (`:app-dialer`): sets `VISIBILITY_PRIVATE` with redacted `publicVersion` notifications on incoming and ongoing call channels so caller identity and SIM label are hidden on the lock screen.
- **Wave 6–8 remote connections, crypto & cross-app secret isolation**:
  - **FTPS/FTP/SMB transport hardening (`:app-files`, `standard` only)**: `FtpClient` enforces `TLSv1.3`/`TLSv1.2`, `HTTPS` hostname verification (`endpointIdentificationAlgorithm`), and `PBSZ 0` / `PROT P` strictly before `USER`/`PASS`; rejects CR, LF, NUL, and ISO control characters in all FTP verbs/arguments; validates `PASV` peer IP against the control socket; requires explicit acknowledgement via an amber warning banner for plaintext FTP. `SmbClient` enforces packet signing (`withSigningRequired(true)`) with SMB3 encryption on by default and explicit amber warnings when switched to signing-only mode.
  - **Remote credential hygiene (`:app-files`, `:core:sync`)**: credentials stored solely in `KeystoreKeyManager`-encrypted storage (`RemoteConnectionStore`), never pre-filled in `RemoteConnectionEditorSheet`, wiped in `CharArray` buffers after use, and redacted across URLs/logs/errors via centralized `redactSensitiveUrlAndText`.
  - **Cross-app secret isolation (all 13 modules / 8 apps)**: `android:allowBackup="false"`, `android:usesCleartextTraffic="false"` with system-CA-only `network_security_config.xml`, and `<cloud-backup>` + `<device-transfer>` exclusions in `data_extraction_rules.xml` across all **8/8** apps; strictly scoped `FileProvider` in **6/8** apps (`:app-messages` re-added exposing solely `cacheDir/mms_handoff/` for Arca handoff; `:app-clock` and `:app-suite` declare none); **5-minute (`300_000L` ms)** `SafFileHelper.cleanupSharedCache` sweep for `cacheDir/shared/` and `cacheDir/mms_handoff/` with canonical-root containment and symlink skipping; `VaultFileManager` requires explicit app-private `stagingDir`; share choosers attach `ClipData` with `FLAG_GRANT_READ_URI_PERMISSION`; `EXTRA_IS_SENSITIVE = true` set on sensitive clipboard copies (contacts & messages); `0` `Log.[vdiwe]` calls in `src/main` across all 13 modules; **13 automated blocking checks** in `scripts/audit_zero_ai_and_security.ps1` (adding Check #12 `usesCleartextTraffic="false"` and Check #13 enforcing `GuestAttachmentSandboxService` has `isolatedProcess="true"` and `exported="false"`).
  - **Wave 9–10 threat-model notes**: Arca isolates untrusted document parsing via Safe Rust parsers, an ephemeral 0-import Wasm sandbox, and Android `isolatedProcess` (Wall 0) with 0 permissions and offline-only execution. `PharosMessages`'s optional fallback performs basic `isolatedProcess` inspection plus EXIF-stripped raster re-encoding — neither claims immunity to OS kernel bugs or a compromised device.
  - License & attribution: GPL-3.0-or-later with Section 7(b) Additional Terms (`team-ph4r0s/PharosSuite`; `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`; `@team-ph4r0s`, `@ph4r0s-team`).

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
