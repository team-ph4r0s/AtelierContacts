# Pharos Suite Architecture

## Overview

The **Pharos Suite** monorepo (`rootProject.name = 'PharosSuite'`, v2.2.0, `versionCode 4`, `versionName 2.2.0`, [github.com/team-ph4r0s/PharosSuite](https://github.com/team-ph4r0s/PharosSuite)) comprises **13 Gradle modules**: five shared `:core:*` libraries and eight Android applications (seven standalone dual-edition apps plus the optional `PharosSuite` hub/updater app in `standard` only) built with Kotlin, Jetpack Compose, Material 3, and Room. The suite ships with zero telemetry, zero ads, no Firebase, and no Google Play Services.

It is maintained by Pharos Team (`@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven`; GitHub org accounts `@team-ph4r0s` and `@ph4r0s-team`).

```text
PharosSuite/
├── core/
│   ├── :core:common     domain models, normalization, RU/EN transliteration, T9,
│   │                    duplicate detection, health analysis, SAF helpers, formatters,
│   │                    support links, StrictMode helper
│   ├── :core:crypto     PHAR02 streaming AES-256-GCM, PHAR03 & PHRK02 multi-suite streams
│   │                    (AES-256-GCM, GOST R 34.12-2015 Kuznyechik CTR+HMAC-SHA256,
│   │                    Cascade AES+Kuznyechik via HKDF-SHA256), DirectoryVaultEngine
│   │                    (Cryptomator-style sharded directory vaults), ATEL01 read compat,
│   │                    PBKDF2-HMAC-SHA256, Keystore wrapper, biometric helper, buffer hygiene
│   ├── :core:design     Material 3 themes, app accents, typography, spacing, shapes,
│   │                    haptics, adaptive navigation, 120Hz motion & overlay hosts,
│   │                    privacy shield, update/help/about UI
│   ├── :core:interop    suite registry (7 apps + hub), pharos:// & pharos-*:// deep-link
│   │                    parser/router, PHSTE1 binary suite backup codec (PHAR02-wrapped)
│   └── :core:sync       opt-in E2EE sync engine, WorkManager worker, HLC merge & conflicts,
│                        HostAllowlist + PharosHttpClient, NetworkAuditLogger,
│                        OAuth 2.0 PKCE (Custom Tabs), GDrive / Yandex / WebDAV / Proton SAF,
│                        opt-in zero-PII GitHub Releases update checker & release-list parser
├── app-suite/           PharosSuite (optional GitHub hub & verified updater, standard only)
├── app-contacts/        PharosContacts (address book, cleanup, duplicates, birthdays, vCard)
├── app-dialer/          PharosDialer (T9 search, call log, SIM routing, 3-tier call recording)
├── app-messages/        PharosMessages (default SMS/MMS, live observer, +7/8 dedup, Arca banner)
├── app-calendar/        PharosCalendar (offline events, recurrence, birthday markers)
├── app-notes/           PharosNotes (Easy Notes UX, voice memos, graph, reminders, PHAR02 lock)
├── app-clock/           PharosClock (alarms, timers, stopwatch, world clock)
├── app-files/           PharosFiles (Recents/Trash/queue, PHRK02 live vaults & DocumentsProvider,
│                        optional MANAGE_EXTERNAL_STORAGE, archives, .phvault; SFTP/SMB/FTP/WebDAV in standard)
├── docs/                architecture, OAuth setup, visual assets
├── fastlane/            store metadata (en-US, ru-RU)
└── scripts/             i18n/manifest/security audits, icon generation, APK verification
```

## Module inventory

### Core libraries

| Module | Namespace | Depends on | Responsibility |
| --- | --- | --- | --- |
| `:core:common` | `team.pharos.common` | — | Shared domain models, phone/name normalization, RU/EN transliteration, `T9Matcher`, `DuplicateDetector`, `ContactHealthAnalyzer`, `SafFileHelper`, `DateTimeFormatters`, `SupportLinks`, `PharosStrictMode` |
| `:core:crypto` | `team.pharos.crypto` | — | `PharosVaultStream` (`PHAR02` / `PHAR03` / `PHRK01` / `PHRK02`), `DirectoryVaultEngine` & `DirectoryVaultKeyHandle` (sharded live vaults), `VaultCipherSuite`, `KuznyechikEngine` (GOST R 34.12-2015 / RFC 7801), `CryptoVaultEngine` (legacy `ATEL01` read compat), `KeystoreKeyManager`, `BiometricVaultHelper`, `VaultFileManager` (app-private `stagingDir`) |
| `:core:design` | `team.pharos.design` | `:core:common` | `PharosTheme` (`Mineral Light`, `Deep Harbor Dark`, `AMOLED`, optional Android 12+ dynamic color), `PharosAppAccent` (incl. `BEACON`), WCAG 2.1 AA contrast helper, `PharosMotion`, `PharosTabContainer`, `PharosOverlayHost`, `PharosStateOverlayHost`, `PharosBottomBar`, `PharosNavRail`, `PharosPrivacyShield` / `PharosPrivacyShieldController`, `PharosAboutSupportSheet`, `PharosUpdateComponents` |
| `:core:interop` | `team.pharos.interop` | `:core:common`, `:core:crypto` | `PharosSuiteApps` (`SUITE` / `hub` / `allWithHub` + 7 apps), `ArcaSafeOpener` (signature-pinned `org.arca.viewer` bridge), `PharosDeepLink`, `PharosDeepLinkParser`, `PharosInteropRouter`, `PharosSuiteBackupCodec` (`PHSTE1`) |
| `:core:sync` | `team.pharos.sync` | `:core:common`, `:core:crypto`, `:core:design` | `SyncEngine`, `PharosSyncWorker`, `SyncScheduler`, `SyncMergeEngine`, `HybridLogicalClock`, Room `SyncDatabase`, `HostAllowlist`, `PharosHttpClient`, `NetworkAuditLogger`, `PersistentNetworkAudit` (`redactSensitiveUrlAndText`), `PharosOAuthManager`, `PkceUtils`, `OAuthTokenStore`, cloud providers, `GitHubReleaseUpdateChecker` (`checkForUpdate`, `fetchRecentReleases`), `GitHubReleaseParser` (`parseReleaseList`), `UpdatePreferences`, shared setup/conflict/audit UI |

### Applications

| Module | Application ID | Accent (`PharosAppAccent`) | Light / Dark primary | Deep links |
| --- | --- | --- | --- | --- |
| `:app-suite` | `team.pharos.suite` | `BEACON` | `#0F4C81` / `#60A5FA` | `pharos-suite://...` (`standard` only) |
| `:app-contacts` | `team.pharos.contacts` | `COBALT` | `#1D5BD6` / `#5A93FF` | `pharos://contacts/...`, `pharos-contacts://...` |
| `:app-dialer` | `team.pharos.dialer` | `EMERALD` | `#0B7550` / `#34D399` | `tel:`, `pharos://dialer/...`, `pharos-dialer://...` |
| `:app-messages` | `team.pharos.messages` | `COBALT` | `#1D5BD6` / `#5A93FF` | `sms:`, `smsto:`, `mms:`, `mmsto:`, `pharos://messages/...`, `pharos-messages://...` |
| `:app-calendar` | `team.pharos.calendar` | `TEAL` | `#0B7A8C` / `#38BDF8` | `pharos://calendar/...`, `pharos-calendar://...` |
| `:app-notes` | `team.pharos.notes` | `AMBER` | `#9C580C` / `#F5A623` | `pharos://notes/...`, `pharos-notes://...` |
| `:app-clock` | `team.pharos.clock` | `INDIGO` | `#3B4FD8` / `#818CF8` | `pharos://clock/...`, `pharos-clock://...` |
| `:app-files` | `team.pharos.files` | `SLATE` | `#334155` / `#38BDF8` | `pharos://files/...`, `pharos-files://...` |

## UI motion, navigation, and responsiveness

All eight apps share the `:core:design` motion and navigation primitives tuned for high-refresh displays:

- **Tab switching with preserved state (`PharosTabContainer`)**: wraps `AnimatedContent` with a GPU-composited fade and subtle vertical slide (`TAB_FADE_IN_MS = 140`, `TAB_FADE_OUT_MS = 90`, `TAB_SLIDE_DIVISOR = 48`) and `rememberSaveableStateHolder()` keyed by tab enum name so per-tab scroll positions and saveable state survive tab changes.
- **GPU-composited overlays (`PharosOverlayHost` and `PharosStateOverlayHost`)**: render sheets, editors, and detail views inside `graphicsLayer` with a horizontal slide + fade (`OVERLAY_ENTER_MS = 200`, `OVERLAY_EXIT_MS = 150`). `PharosStateOverlayHost` retains the exiting non-null item at full bounds during dismissal to avoid blank frames and accepts a `contentKey` so in-place updates do not replay transitions.
- **Spring-animated navigation pill (`PharosBottomBar` / `PharosNavRail`)**: animates selection progress and icon scale with damped springs (`dampingRatio = 0.78f`, `stiffness = 520f` in both `PharosAdaptiveNavigation.kt` and `PharosMotion`).
- **Isolated high-frequency streams**:
  - In `PharosClock`, `ClockViewModel` exposes `stopwatchTickMillis: StateFlow<Long>` and `activeTimerRemainingMillis: StateFlow<Map<Long, Long>>` separately from `uiState`, so elapsed-time ticks never trigger full-screen state emissions or recomposition outside the readout.
  - In `PharosDialer`, `RecordingDiagnosticScreen` keeps its 10-second microphone/call-recording probe loop isolated and throttles UI bar updates to `PROBE_UI_EMIT_INTERVAL_MS = 100L` across `28` RMS bars instead of pushing raw sample ticks through `DialerViewModel.uiState`.
- **Off-main-thread computation**: list filtering, search indexing, T9/call-log grouping, calendar occurrence expansion/agenda filtering, file sorting, message thread filtering/metadata mapping, and note graph layout/backlink resolution run on `Dispatchers.Default` (via `withContext(Dispatchers.Default)`, `viewModelScope.launch(Dispatchers.Default)`, or `.flowOn(Dispatchers.Default)`).

## Cross-app deep links (`:core:interop`)

`PharosDeepLinkParser` accepts both the unified `pharos://<app>/<path>` scheme and per-app `pharos-<app>://<path>` schemes. `PharosInteropRouter` resolves the target package explicitly (`setPackage(link.app.packageId)`), prefers the unified scheme, and falls back to the per-app scheme when needed.

| App | Paths | Query parameters |
| --- | --- | --- |
| `contacts` | `open`, `new` | `id` (`open`); `phone`, `name` (`new`) |
| `dialer` | `dial`, `recordings` | `phone` (required for `dial`, optional filter for `recordings`) |
| `messages` | `thread`, `compose` | `target` (`thread`); `phone`, `body` (`compose`) |
| `calendar` | `date`, `new` | `day` (optional epoch day); `title`, `day` (`new`) |
| `notes` | `open`, `new` | `uid`, `title` (`open`); `title`, `body`, `tags`, `label`, `contactRef` (`new`) |
| `clock` | `tab` | `name` (default `alarms`) |
| `files` | `browse` | `path` (validated relative path; rejects leading slashes, `\`, `:`, `.`/`..`, trailing dots/spaces, and Windows reserved names) |

Key cross-app flows:

- **`CreateNote(title, body, tags, label, contactRef)`**: `PharosInteropRouter.createNote(...)` strips control characters, enforces parameter bounds, and launches `PharosNotes` to prefill a note tagged with context. Trigger sites exist in:
  - `PharosContacts` (`ContactDetailScreen.kt`, `PharosContactsNav.kt`)
  - `PharosDialer` (`RecentsScreen.kt`, `PharosDialerNav.kt`)
  - `PharosMessages` (`ConversationDetailScreen.kt`)
  - `PharosCalendar` (`EventDetailSheet.kt`)
- **SMS handoff (`openSmsThread` / `composeSms`)**: targets `PharosMessages` first and falls back to `Intent.ACTION_SENDTO` with `smsto:` when `PharosMessages` is not installed.

Parser validation rejects blank or oversized URIs (`MAX_URI_LENGTH = 512`), oversized query keys or values (`MAX_PARAM_LENGTH = 256`), fragments (`#`), control characters, duplicate query keys, malformed UTF-8 percent escapes, and invalid path segments. Literal `+` signs in phone numbers are preserved during query decoding while `%2B` decodes to `+` and `%20` decodes to space.

## PharosNotes link colors & graph rendering

`PharosNotes` supports configurable coloring and labeling for note-to-note graph edges and wikilinks (`app-notes/src/main/java/team/pharos/notes/core/NoteLinkColorModels.kt` and `data/NoteLinkColorStore.kt`):

- **`NoteLinkColorPreset`**: 7 semantic presets — `SLATE` (Default), `COBALT` (Contact), `EMERALD` (Project), `AMBER` (Idea), `TEAL` (Task), `INDIGO` (Reference), and `ROSE` (Important) — with default tag mappings for cross-app notes (`contact`, `call`, `sms`, `event`).
- **`NoteLinkColorMode`**: `CUSTOM_OR_TAG` (custom edge color, then edge metadata, then tag color), `BY_TAG`, `BY_NOTEBOOK`, and `DIRECTION`.
- **`NoteLinkColorStore`**: persists mode, per-edge styles (`uid->uid` preferred, `id->id` fallback) with sanitized relation labels (`MAX_EDGE_RELATION_LABEL_LENGTH = 24`), and tag color overrides.
- **Backup/sync persistence (`FLAG_HAS_LINK_COLORS = 0x02`)**: inside `NotesSyncCodec` (`PHNOT1`, `app-notes/src/main/java/team/pharos/notes/sync/NotesSyncController.kt`), header flag `0x02` signals that a serialized JSON block of link color preferences is attached to the note snapshot so custom graph colors survive E2EE sync and backup restore.
- **Precomputed graph geometry (`PreparedGraphGeometry`)**: `BacklinksAndGraphScreen` computes node positions (`computeGraphLayout`), `nodeById` lookup map, edge segments, arrowheads, and measured `TextLayoutResult` labels before entering `Canvas`. The draw pass only iterates over prebuilt immutable geometry lists without allocating layout objects or measuring text per frame.

## Arca viewer integration & MMS attachment isolation

Pharos Suite integrates with the external offline-only viewer **[Arca](https://github.com/team-ph4r0s/arca)** (`org.arca.viewer`, 0 permissions) for isolated viewing of untrusted attachments and documents:

- **`PharosSuite` catalog entry (`SuiteCatalog.ARCA`)**: ships Arca as an offline-only catalog entry with zero permissions, `.apk.sha256` verification, a **separate pinned signing certificate SHA-256** (`3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`), and 1-tap deep link `pharos-suite://app/arca`.
- **Arca isolation model**: parses untrusted formats with Safe Rust parsers inside an ephemeral zero-import Wasm sandbox hosted in an Android `isolatedProcess` (Wall 0) with zero permissions and no network access.
- **Signature-pinned bridge (`:core:interop`, `ArcaSafeOpener`)**: sends explicit `ACTION_SEND` intents strictly for `content://` URIs with non-blank authority (`ClipData` + `FLAG_GRANT_READ_URI_PERMISSION`, never `Intent.createChooser`), validates a single signer matching Arca's pinned SHA-256 in constant time (`MessageDigest.isEqual`), and falls back to `pharos-suite://app/arca` or `https://github.com/team-ph4r0s/arca/releases` when prompting installation.
- **Arca-only safe opening (ON by default)**:
  - **`PharosMessages`**: observes incoming SMS changes live via `ContentObserver`, resolves local contact names, deduplicates `+7` / `8` conversation threads, runs preflight `ArcaSafeOpener.inspectArca` verification before staging MMS attachments in `cacheDir/mms_handoff/` (`MAX_MMS_HANDOFF_BYTES = 32 MiB`, `DEFAULT_HANDOFF_MAX_AGE_MS = 300_000L` / 5-minute auto-wipe, exposed exclusively through `FileProvider`), renders an in-app **Arca verification status banner** (`ArcaInboxBanner`) when Arca is missing or unofficially signed, and surfaces an explicit `ROLE_SMS` exclusivity notice.
  - **`PharosFiles`**: defaults to opening documents/attachments in Arca (including from the Recents hub and live directory vaults).
  - **`PharosNotes`**: defaults to opening non-voice file attachments in Arca; voice memos remain inline.
  - Across all three apps, **Arca must be installed** when Arca-only mode is enabled, and an explicit warning is displayed if an unofficial signature is detected.
- **Optional fallback in `PharosMessages` (`app-messages/.../sandbox/`)**: disabling Arca-only mode routes attachments over `Messenger` IPC to `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `android:exported="false"`, zero network, zero persistent writes), paired with `GuestPayloadAnalyzer` and `GuestAttachmentInspector`:
  - Enforces a `16 MiB` limit; inspects magic bytes, ZIP/APK/OOXML entry names (`256` max, no extraction), PDF active triggers, HTML/SVG/script markers, filename bidi/zero-width/double-extension spoofing, and MIME/extension mismatches.
  - Emits sanitized UTF-8 previews (`<= 16 KiB`) only for plain text, re-encodes safe rasters (`PNG`, `JPEG`, `GIF`, `WEBP`) to fresh EXIF-stripped PNG (`<= 768 px`, `<= 512 KiB`), and blocks dangerous or unsupported Office/PDF/ZIP files.
  - **Honest limitation**: the guest fallback provides basic isolated inspection and platform raster re-encoding; it does not match Arca's Rust/Wasm sandbox, and neither mechanism claims immunity to OS kernel bugs or a compromised device.

## Inline voice memos, Easy Notes parity & recording consent (`PharosNotes`, `PharosDialer`)

- **`PharosNotes` Easy Notes parity & locked-note hardening**: supports quick-create actions, interactive checklist cards, paper styles, font presets, vector badges, drag-and-drop reordering, built-in local reminders (`SCHEDULE_EXACT_ALARM`), and home widgets. Locked/encrypted notes scrub plaintext `contentMarkdown` and `tags` when mapped to domain models in `NotesRepository`, and `NoteExportEngine` enforces bounded recursive inline Markdown sanitization (`MAX_MARKDOWN_SANITIZE_DEPTH = 8`) alongside strict HTML CSP export rules.
- **`PharosNotes` inline voice memos**: `VoiceMemoPlayerCard` and `VoiceMemoSheet` render a **48-bar** interactive waveform scrubber (`DEFAULT_WAVEFORM_BAR_COUNT = 48`) supporting tap and drag seek, **`1× / 1.5× / 2×`** playback speeds (`VoiceMemoPlayer.SUPPORTED_PLAYBACK_SPEEDS`), and bounded live amplitude capture during recording (`AmplitudeCaptureBuffer`). Audio playback and attachment access are blocked on locked notes.
- **Unbypassable legal consent gates**: both `PharosNotes` (before voice recording) and `PharosDialer` (`RecordingLegalWarningCard` / `RecordingLegalWarningDialog`, gating atomic auto-record rules toggling, manual recording, and the 10-second diagnostic probe in `RecordingDiagnosticScreen`) require explicit acknowledgement that recording without consent/notice may be illegal depending on local laws and proceeds strictly at the user's own risk and responsibility.

## Encrypted container formats

### `PHAR02` streaming vault (`:core:crypto`)

Primary encrypted format written by `PharosVaultStream` for cloud sync snapshots, `.phvault` archives, locked notes (`PharosNotes`), encrypted call recordings (`.phrec` in `PharosDialer`), and suite backups:

```text
Header (60B, big-endian):
  MAGIC("PHAR02", 6B) | VERSION(0x02, 1B) | KDF_ID(0x01, 1B) |
  ITERATIONS(4B) | CHUNK_SIZE(4B) | SALT(32B) | BASE_NONCE(12B)

Chunks:
  LENGTH(4B BE) | AES-256-GCM ciphertext + 16B tag
```

- KDF: PBKDF2-HMAC-SHA256 (`DEFAULT_ITERATIONS = 600_000`, accepted range `100_000..2_000_000`).
- Default chunk size: `65_536` bytes (accepted range `1_024..4_194_304`).
- Per-chunk nonce: `baseNonce XOR bigEndian(chunkIndex)` (bytes 4..11).
- Per-chunk AAD: `headerBytes(60B) || chunkIndex(8B BE) || isFinal(1B)`.
- Sensitive `CharArray` passphrases, keys, and plaintext buffers are wiped in `finally` blocks.

### `PHAR03` multi-suite streaming vault (`:core:crypto`)

Supported by `PharosVaultStream` and `PharosFiles` `.phvault` archive creation alongside `PHAR02` (`v2.0.0` compatible):

```text
Header (61B, big-endian):
  MAGIC("PHAR03", 6B) | VERSION(0x03, 1B) | KDF_ID(0x01, 1B) | CIPHER_SUITE_ID(1B) |
  ITERATIONS(4B) | CHUNK_SIZE(4B) | SALT(32B) | BASE_NONCE(12B)
```

- `VaultCipherSuite`:
  - `0x01` `AES_256_GCM`: streaming `AES/GCM/NoPadding` (128-bit tag).
  - `0x02` `KUZNYECHIK_256`: pure-Kotlin **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`KuznyechikEngine`, verified against **RFC 7801 Section 5**) in CTR mode with Encrypt-then-MAC `HMAC-SHA256` (`32`-byte tag).
  - `0x03` `CASCADE_AES_KUZNYECHIK`: inner Kuznyechik-CTR + HMAC-SHA256 wrapped inside outer `AES-256-GCM`, with independent **HKDF-SHA256** keys per layer and role; inner HMAC is checked before inner CTR decryption.
- `PharosVaultStream.inspectCipherSuite` detects the cipher suite from the first 61 bytes without decrypting.

### `PHRK02` raw-key streams & Cryptomator-style directory vaults (`:core:crypto`, `:app-files`)

`PharosFiles` provides live encrypted directory vaults backed by `DirectoryVaultEngine` (`:core:crypto`), `VaultSessionManager`, and `PharosVaultDocumentsProvider` (`:app-files`):

```text
PHRK02 Header (56B, big-endian):
  MAGIC("PHRK02", 6B) | VERSION(0x02, 1B) | CIPHER_SUITE_ID(1B) |
  CHUNK_SIZE(4B) | SALT(32B) | BASE_NONCE(12B)
```

- **Master key & on-disk layout**: `vault.pharos.json` stores authenticated metadata and a 64-byte master key (`contentKey[32] || nameKey[32]`) wrapped with PBKDF2-HMAC-SHA256 + AES-256-GCM (AAD binds `vaultId` and `cipherSuite.id`). Subdirectories are sharded under `d/<2-char hex>/<62-char hex>` keyed by `SHA-256(dirId)`; encrypted files (`<encName>.phf`) use `PHRK02` with HKDF-SHA256 domain-separated per-suite subkeys (`AES_256_GCM`, `KUZNYECHIK_256`, or `CASCADE_AES_KUZNYECHIK`), and subdirectory pointers (`<encName>.phd`) use AES-256-GCM (`0x01 || iv(12B) || ct+tag`).
- **Biometric unlock & auto-lock**: `VaultSessionManager` holds active key handles only while unlocked, supports optional Keystore-wrapped biometric unlock, and wipes handles on manual lock or auto-lock timeout.
- **Zero-plaintext `DocumentsProvider` (`PharosVaultDocumentsProvider`)**: exposes only vaults with `exposeInDocumentsProvider == true` to the Android system file picker (`android:permission="android.permission.MANAGE_DOCUMENTS"`). Locked vaults expose zero filenames, listings, sizes, timestamps, or streams. All reads and writes stream through `ParcelFileDescriptor.createReliablePipe` on a bounded daemon executor with zero plaintext temporary files written to disk.

### Legacy `ATEL01` read compatibility (`:core:crypto`)

`CryptoVaultEngine.decryptAny` and `PharosVaultStream.decryptStream` detect `PHAR02` first and transparently fall back to buffered `ATEL01` decryption (capped at `128 MiB` in stream fallback):

```text
MAGIC("ATEL01", 6B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) |
SALT(32B) | IV(12B) | AES-256-GCM ciphertext + 16B tag
```

### `PHSTE1` suite backup (`:core:interop`)

`PharosSuiteBackupCodec` bundles snapshots from any subset of the 7 apps (`contacts`, `dialer`, `messages`, `calendar`, `notes`, `clock`, `files`) into a single deterministic binary payload wrapped inside a `PHAR02` envelope (`MIN_PASSPHRASE_LENGTH = 8`, `MAX_MODULES = 16`, `MAX_TOTAL_PAYLOAD_BYTES = 64 MiB`):

```text
Header (big-endian):
  MAGIC("PHSTE1", 6B) | VERSION(2B) | FLAGS(2B) | CREATED_AT_MS(8B) |
  SUITE_VERSION_LEN(2B) | SUITE_VERSION_UTF8 | MODULE_COUNT(4B)

Per module (sorted by appId):
  APP_ID_LEN(2B) | APP_ID_UTF8 | SCHEMA_VERSION(4B) | PAYLOAD_LEN(4B) |
  SHA256_DIGEST(32B) | PAYLOAD
```

`decryptSuiteVault` accepts `PHAR02` envelopes only, enforces bounded output size, and verifies every module's `SHA-256` digest before returning plaintext snapshots.

## Opt-in GitHub Releases update checker (`:core:sync`)

`GitHubReleaseUpdateChecker` provides an unauthenticated, zero-PII update check for `standard` builds:

- **Schedule (`UpdateCheckInterval` / `UpdatePreferences`)**: `DISABLED` (0 days / off), `EVERY_7_DAYS` (default), `EVERY_14_DAYS`, `EVERY_21_DAYS`, or `EVERY_30_DAYS`, plus on-demand manual checks. Dismissed release tags and last-check timestamps live in private `SharedPreferences` (`pharos_update_prefs`).
- **Offline isolation**: when `isOfflineEdition` is `true`, `checkForUpdate()` and `checkIfScheduled()` return `UpdateCheckOutcome.DisabledInOfflineEdition` without opening a socket.
- **Transport safety**: HTTPS only to `api.github.com` with `followRedirects = false`, static headers (`User-Agent: PharosUpdater/1.0`, `Accept: application/vnd.github+json`), `CONNECT_TIMEOUT_MS = 10_000`, `READ_TIMEOUT_MS = 15_000`, and bounded response reads (`GitHubReleaseParser.MAX_RELEASE_JSON_BYTES`). No device identifiers, tokens, or telemetry are sent.
- **Auditing**: every check attempt is recorded via `NetworkAuditLogger` under provider type `UPDATE_CHECK`.
- **Release history (`fetchRecentReleases`)**: fetches up to `20` recent published stable releases via `GitHubReleaseParser.parseReleaseList` (`MAX_RELEASE_LIST_JSON_BYTES = 512 KiB`, `MAX_ASSET_BYTES = 64 MiB`) and returns `ReleaseListOutcome` (`Success` / `Failure` / `DisabledInOfflineEdition`).

## `PharosSuite` verified download & install pipeline (`:app-suite`)

`:app-suite` (`standard` flavor only) acts as an optional companion hub and verified updater for all 7 standalone apps (in both `standard` and `offline` editions) and for itself:

1. **Metadata fetch & local cache (`SuiteUpdateRepository` / `SuiteBackgroundUpdateWorker`)**: calls `GitHubReleaseUpdateChecker` (`api.github.com`) with bounded concurrency (`MAX_CONCURRENT_REQUESTS = 3`), caches sanitized public release metadata in `release_cache.json` (capped at `512 KiB`), and schedules periodic checks via WorkManager (`WORK_NAME = "pharos_suite_update_check"`).
2. **Allowlisted download (`SuiteDownloadClient`)**: performs unauthenticated HTTPS `GET` requests with `instanceFollowRedirects = false`, `useCaches = false`, and manual redirect validation up to `MAX_REDIRECT_HOPS = 3`.
   - Initial hop is restricted strictly to `https://github.com/team-ph4r0s/<repo>/releases/download/<tag>/<file>` (no query, fragment, userinfo, custom port, or traversal segments).
   - Redirect hops are restricted to `github.com`, `objects.githubusercontent.com`, and `release-assets.githubusercontent.com`.
   - Response sizes are capped at `MAX_CHECKSUMS_BYTES = 64 KiB` and `MAX_APK_BYTES = 64 MiB`.
   - Files stream into canonicalized `pharos_downloads/<name>.part` with path-containment checks and cleanup on error/cancel.
   - Every hop is logged to `NetworkAuditLogger` under provider type `SUITE_UPDATER`.
3. **Checksum parsing (`Sha256SumsParser`)**: strictly decodes UTF-8 (`CodingErrorAction.REPORT`), caps input at `MAX_SUMS_BYTES = 64 KiB`, accepts only `<64-hex>  <safe-filename>` lines, rejects duplicates and traversal names, and compares digests in constant time via `MessageDigest.isEqual`.
4. **Archive & policy verification (`ApkIntegrityVerifier`)**: streams the downloaded APK to compute SHA-256 and matches it in constant time against `SHA256SUMS.txt`; inspects archive metadata via `PackageManager.getPackageArchiveInfo` (`GET_SIGNING_CERTIFICATES` on API 28+ / `GET_SIGNATURES` on API 26–27 plus `GET_PERMISSIONS`); enforces exact `packageName`, single signer matching pinned `OFFICIAL_CERT_SHA256` (rejecting multi-signer APKs), positive non-downgrade `versionCode`, and explicit rejection of both `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` for `AppEdition.OFFLINE` (`OFFLINE_HAS_INTERNET`).
5. **Session-based installation (`SuitePackageInstaller` / `SuiteInstallResultReceiver`)**: verifies canonical containment inside `cacheDir/pharos_downloads/` (rejecting symlinks), re-hashes the APK in constant time against `expectedSha256Hex` while streaming into `PackageInstaller.Session` (`MODE_FULL_INSTALL`, `fsync`) to eliminate TOCTOU tampering, generates a 128-bit (`16`-byte) `SecureRandom` hex nonce bound to the `sessionId`, and commits with a `PendingIntent` targeting the non-exported `SuiteInstallResultReceiver`. The receiver validates the nonce in constant time, verifies confirmation intents (`component` or `CONFIRM_INSTALL` / `CONFIRM_PERMISSIONS` with `package`/`session` schemes only), emits typed `InstallResultStatus` events, and deletes the temporary APK on completion, cancellation, or failure.

## Distribution flavors & isolation

The 7 standalone `:app-*` modules each define `flavorDimensions += 'distribution'` with two flavors (`offline` and `standard`). `:app-suite` defines the `standard` flavor only:

| Flavor | Manifest network permissions | Target use |
| --- | --- | --- |
| `offline` (7 core apps) | None (`INTERNET` and `ACCESS_NETWORK_STATE` absent) | Air-gapped devices, F-Droid, strictly local operation (can still update via `PharosSuite` without gaining `INTERNET`) |
| `standard` (7 core apps) | `INTERNET`, `ACCESS_NETWORK_STATE` (from `src/standard/AndroidManifest.xml`) | Opt-in E2EE cloud sync, remote file servers, and optional update checks |
| `standard` (`:app-suite`) | `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, `POST_NOTIFICATIONS` (from `app-suite/src/standard/AndroidManifest.xml`) | Optional GitHub hub, checksum/signature verification, and `PackageInstaller.Session` updates |

Isolation guarantees:

- **Core library manifests**: zero `:core:*` manifests declare any Android permissions.
- **Base app manifests**: zero `app-*/src/main/AndroidManifest.xml` files (including `app-suite/src/main/AndroidManifest.xml`) declare `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM` (enforced by `scripts/audit_i18n_and_manifests.ps1` and `scripts/audit_zero_ai_and_security.ps1`). Optional `MANAGE_EXTERNAL_STORAGE` is declared **strictly in `app-files/src/main/AndroidManifest.xml` only** (zero in the other 7 apps) and falls back cleanly to Android SAF when not granted. Merged `offline` APKs carry `0` active network permissions.
- **Standard-only networking**: only `app-*/src/standard/AndroidManifest.xml` declares network permissions (`app-suite/src/standard/AndroidManifest.xml` also adds `REQUEST_INSTALL_PACKAGES` and `POST_NOTIFICATIONS`). `app-suite/src/main/AndroidManifest.xml` scopes its deep-link filter strictly to `pharos-suite://app`.
- **Cleartext disabled across all 8 apps**: all 8 `app-*/src/main/AndroidManifest.xml` files set `android:usesCleartextTraffic="false"` (`8/8`) and reference a system-CA-only `network_security_config.xml`.
- **`FileProvider` & `DocumentsProvider` scoping**: 6/8 apps (`:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-files`) declare non-exported `FileProvider`; `:app-messages` exposes strictly `cacheDir/mms_handoff/` for Arca handoff. `:app-files` additionally declares `PharosVaultDocumentsProvider` (`${applicationId}.vault.documents`, `android:permission="android.permission.MANAGE_DOCUMENTS"`) for opt-in unlocked directory vaults. `:app-clock` and `:app-suite` declare no content providers.
- **Android backup disabled & privacy shield**: all 8 app modules set `android:allowBackup="false"` (`8/8`), `android:dataExtractionRules="@xml/data_extraction_rules"` (both `<cloud-backup>` and `<device-transfer>` exclusions), and `android:fullBackupContent="@xml/backup_rules"`. `PharosPrivacyShield` (`FLAG_SECURE`) protects main windows and sensitive dialogs/sheets (vault passphrases, remote credentials/SSH keys, locked notes, call recordings, Arca/guest dialogs, sync overlays) across all 8 apps.
- **Shared export hygiene & staging**: `SafFileHelper.cleanupSharedCache` sweeps `cacheDir/shared/` and `SmsRepository` sweeps `cacheDir/mms_handoff/` with a 5-minute (`300_000L` ms) TTL (canonical-root containment, symlink skip); `VaultFileManager.writeEncryptedStream` requires an explicit app-private `stagingDir`; share choosers attach `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION`; sensitive clipboard copies set `EXTRA_IS_SENSITIVE = true`.
- **Zero production `Log.*` & automated audit**: `0` `Log.[vdiwe]` calls in `src/main` across all 13 modules; `scripts/audit_zero_ai_and_security.ps1` enforces **13 blocking checks** over tracked files and commit history (including Check #12 `usesCleartextTraffic="false"` and Check #13 `GuestAttachmentSandboxService` `isolatedProcess="true"` & `exported="false"`).
- **`:app-files` protocol dependency isolation**: SFTP/SMB/FTP/WebDAV libraries are scoped strictly to `standardImplementation` in `app-files/build.gradle`:
  - `com.github.mwiede:jsch:2.28.10`
  - `com.hierynomus:smbj:0.15.0` (excluding `org.bouncycastle:bcprov-jdk15on`)
  - `org.bouncycastle:bcprov-jdk18on:1.87`
  Remote client implementations (`SftpClient`, `SmbClient`, `FtpClient`, `WebDavRemoteClient`, `SshKeyManager`, `TofuHostKeyStore`, and remote UI sheets) live under `app-files/src/standard/`, while `app-files/src/offline/java/team/pharos/files/remote/RemoteFilesBridgeFactory.kt` supplies a local stub so `offline` APKs contain zero remote-protocol libraries or code.
- **Shared `:core:sync` linkage**: all apps link `:core:sync` via `implementation project(':core:sync')` for shared sync/conflict/audit UI and codec types; because `:core:sync` declares zero manifest permissions, `offline` APKs cannot open network sockets at the Android OS level.

## Data flow

```mermaid
flowchart LR
    UI["App UI (:app-*)"] --> DESIGN["Design & Motion (:core:design)"]
    UI --> COMMON["Shared Logic (:core:common)"]
    UI --> INTEROP["Deep Links & PHSTE1 (:core:interop)"]
    COMMON --> DB["Local Room DB / Android Providers"]
    INTEROP --> CRYPTO["Vault Engine (:core:crypto)"]
    COMMON --> CRYPTO
    CRYPTO --> SAF["SAF Export (.phvault / vCard)"]
    CRYPTO -->|"standard flavor network permission"| SYNC["E2EE Sync & Updater (:core:sync)"]
    SYNC --> ALLOW["HostAllowlist & PharosHttpClient"]
    ALLOW --> AUDIT["NetworkAuditLogger"]
    ALLOW --> CLOUD["User Cloud (GDrive / Yandex / WebDAV / Proton SAF)"]
    ALLOW --> GH["api.github.com (opt-in releases only)"]
    SUITE["PharosSuite (:app-suite, standard only)"] --> DOWNLOAD["SuiteDownloadClient (GitHub allowlist)"]
    DOWNLOAD --> AUDIT
    DOWNLOAD --> SUMS["Sha256SumsParser (constant-time)"]
    SUMS --> VERIFY["ApkIntegrityVerifier (pinned cert + no-INTERNET check)"]
    VERIFY --> INSTALL["SuitePackageInstaller (PackageInstaller.Session + 128-bit nonce)"]
    INSTALL --> RECEIVER["SuiteInstallResultReceiver (non-exported)"]
    INTEROP --> ARCA_BRIDGE["ArcaSafeOpener (pinned cert ACTION_SEND)"]
    ARCA_BRIDGE --> ARCA["Arca (org.arca.viewer, offline, 0 perms, Rust+Wasm+isolatedProcess)"]
    UI -->|"Messages optional fallback"| GUEST["GuestAttachmentSandboxService (isolatedProcess=true)"]
```

## Build, release configuration & signing

- Release version: `v2.2.0` (`versionCode 4`, `versionName 2.2.0`).
- Toolchain: JDK 17, AGP `8.12.3`, Kotlin `2.2.21`, KSP `2.2.21-2.0.5`, Compose UI/Foundation `1.9.4`, Material 3 `1.4.0-beta01`, Room `2.8.1`, WorkManager `2.10.1`, Coroutines `1.10.2`, `compileSdk 36`, `targetSdk 36`, `minSdk 26`.
- All 8 app modules configure `minifyEnabled true` and `shrinkResources true` for `release` builds (15 APKs total: 8 `standard` + 7 `offline`) with `proguard-android-optimize.txt`, per-module `proguard-rules.pro` (plus `proguard-rules-standard.pro` in `:app-files` for `standard` remote protocol clients), and `:core:sync/consumer-rules.pro` (WorkManager and `SyncDatabase` keeps).
- Release signing reads `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD` from environment variables only; keystores stay outside version control.
- Public OAuth Client IDs are injected at build time into `BuildConfig.PHAROS_GDRIVE_CLIENT_ID` and `BuildConfig.PHAROS_YANDEX_CLIENT_ID` for the 7 core apps (see [OAUTH_SETUP.md](OAUTH_SETUP.md)).

## Cross-cutting invariants

- **Zero telemetry**: no analytics SDKs, crash reporters, advertising IDs, Firebase, or Google Play Services in any module.
- **Ciphertext before transport**: `:core:sync` uploads `PHAR02` envelopes only (`pharos-sync/<appId>/snapshot.phvault`).
- **Strict egress**: `HostAllowlist` permits only HTTPS to documented Google/Yandex endpoints and explicitly configured user WebDAV hosts (plaintext HTTP allowed only when `allowInsecureLocalLan` is enabled for RFC 1918 or loopback addresses). `PharosHttpClient` disables automatic redirects and validates every manual hop.
- **Safe network auditing**: `NetworkAuditLogger` records request metadata only — never tokens, passwords, authorization headers, or request/response bodies.
- **Attribution & license**: GPL-3.0-or-later §7(b) attribution lives in `SupportLinks` and `PharosAboutSupportSheet`, referencing Pharos Team (`@team-ph4r0s`, `@Johnny-Wickky`, `@ph4r0s-team`, `@bezpaniki-arch`, `@ghostoftheeleven`), the suite repository (`https://github.com/team-ph4r0s/PharosSuite`), and the voluntary support link (`https://app.lava.top/pharosteam`).
