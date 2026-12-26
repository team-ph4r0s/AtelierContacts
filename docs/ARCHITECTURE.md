# Pharos Suite Architecture

## Overview

The **Pharos Suite** monorepo (`rootProject.name = 'PharosSuite'`) comprises 11 Gradle modules: five shared `:core:*` libraries and six standalone Android applications built with Kotlin, Jetpack Compose, Material 3, Room, and zero telemetry, zero ads, no Firebase, and no Google Play Services.

```text
PharosSuite/
├── core/
│   ├── :core:common     models, normalization, transliteration, T9, duplicate detection,
│   │                    health analysis, SAF helpers, date/time formatters, support links
│   ├── :core:crypto     PHAR02 streaming AES-256-GCM vault, legacy ATEL01 read compat,
│   │                    PBKDF2-HMAC-SHA256, Keystore wrapper, biometric helper, buffer hygiene
│   ├── :core:design     Material 3 theme palettes, 6 app accents, typography, spacing,
│   │                    shapes, haptics, adaptive navigation, About/Support legal sheet
│   ├── :core:interop    suite registry, unified pharos:// & pharos-*:// deep-link parser/router,
│   │                    PHSTE1 binary suite backup codec (wrapped in PHAR02)
│   └── :core:sync       opt-in E2EE sync engine, WorkManager worker, HLC merge & conflicts,
│                        HostAllowlist + PharosHttpClient, NetworkAuditLogger,
│                        OAuth 2.0 PKCE (Custom Tabs), GDrive / Yandex / WebDAV / Proton SAF
├── app-contacts/        PharosContacts (address book, cleanup, duplicates, birthdays, vCard)
├── app-dialer/          PharosDialer (T9 search, call log, SIM routing, 3-tier call recording)
├── app-calendar/        PharosCalendar (offline events, recurrence, birthday markers)
├── app-notes/           PharosNotes (plain/Markdown notes, locked PHAR02 notes, snapshots)
├── app-clock/           PharosClock (alarms, timers, stopwatch, world clock)
├── app-files/           PharosFiles (local file browser, ZIP/TAR/.phvault inspection)
├── docs/                architecture, OAuth setup, visual assets
├── fastlane/            store metadata (en-US, ru-RU)
└── scripts/             i18n/manifest audit and icon generation scripts
```

## Module inventory

### Core libraries

| Module | Namespace | Depends on | Responsibility |
| --- | --- | --- | --- |
| `:core:common` | `team.pharos.common` | — | Shared domain models, phone/name normalization, RU/EN transliteration, `T9Matcher`, `DuplicateDetector`, `ContactHealthAnalyzer`, `SafFileHelper`, `DateTimeFormatters`, `SupportLinks`, `PharosStrictMode` |
| `:core:crypto` | `team.pharos.crypto` | — | `PharosVaultStream` (`PHAR02`), `CryptoVaultEngine` (legacy `ATEL01` read compat), `KeystoreKeyManager`, `BiometricVaultHelper`, `VaultFileManager` |
| `:core:design` | `team.pharos.design` | `:core:common` | `PharosTheme` (`Mineral Light`, `Deep Harbor Dark`, `AMOLED`, optional Android 12+ dynamic color), `PharosAppAccent`, contrast ratio helper (WCAG 2.1 AA), tokens, chrome, `PharosAboutSupportSheet`, `PharosSupportBanner` |
| `:core:interop` | `team.pharos.interop` | `:core:common`, `:core:crypto` | `PharosSuiteApps`, `PharosDeepLink` / `PharosDeepLinkParser`, `PharosInteropRouter`, `PharosSuiteBackupCodec` (`PHSTE1`) |
| `:core:sync` | `team.pharos.sync` | `:core:common`, `:core:crypto`, `:core:design` | `SyncEngine`, `PharosSyncWorker`, `SyncScheduler`, `SyncMergeEngine`, `HybridLogicalClock`, Room `SyncDatabase`, `HostAllowlist`, `PharosHttpClient`, `NetworkAuditLogger`, `PharosOAuthManager`, `PkceUtils`, `OAuthTokenStore`, cloud providers, shared setup/conflict/audit UI |

### Applications

| Module | Application ID | Accent (`PharosAppAccent`) | Light / Dark primary | Deep links |
| --- | --- | --- | --- | --- |
| `:app-contacts` | `team.pharos.contacts` | `COBALT` | `#1D5BD6` / `#5A93FF` | `pharos://contacts/...`, `pharos-contacts://...` |
| `:app-dialer` | `team.pharos.dialer` | `EMERALD` | `#0B7550` / `#34D399` | `tel:`, `pharos://dialer/...`, `pharos-dialer://...` |
| `:app-calendar` | `team.pharos.calendar` | `TEAL` | `#0B7A8C` / `#38BDF8` | `pharos://calendar/...`, `pharos-calendar://...` |
| `:app-notes` | `team.pharos.notes` | `AMBER` | `#9C580C` / `#F5A623` | `pharos://notes/...`, `pharos-notes://...` |
| `:app-clock` | `team.pharos.clock` | `INDIGO` | `#3B4FD8` / `#818CF8` | `pharos://clock/...`, `pharos-clock://...` |
| `:app-files` | `team.pharos.files` | `SLATE` | `#334155` / `#38BDF8` | `pharos://files/...`, `pharos-files://...` |

## Cross-app deep links (`:core:interop`)

`PharosDeepLinkParser` supports both the unified `pharos://<app>/<path>` scheme and per-app `pharos-<app>://<path>` schemes:

| App | Paths | Query parameters |
| --- | --- | --- |
| `contacts` | `open`, `new` | `id` (`open`); `phone`, `name` (`new`) |
| `dialer` | `dial`, `recordings` | `phone` (required for `dial`, optional filter for `recordings`) |
| `calendar` | `date`, `new` | `day` (optional epoch day); `title` (`new`) |
| `notes` | `open`, `new` | `uid`, `title` (`open`); `title`, `body` (`new`) |
| `clock` | `tab` | `name` (default `alarms`) |
| `files` | `browse` | `path` (validated relative path; rejects leading slashes, `:`, `\`, and `..`) |

Parser bounds reject empty or oversized URIs (`MAX_URI_LENGTH = 512`), oversized query keys/values (`MAX_PARAM_LENGTH = 256`), fragments (`#`), control characters, duplicate query keys, and invalid path traversal segments.

## Encrypted container formats

### `PHAR02` streaming vault (`:core:crypto`)

Primary encrypted format emitted by `PharosVaultStream` for cloud sync snapshots, `.phvault` archives, locked notes (`PharosNotes`), encrypted call recordings (`.phrec` in `PharosDialer`), and suite backups:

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
- Sensitive `CharArray` passphrases and key/plaintext buffers are zeroed in `finally` blocks.

### Legacy `ATEL01` compatibility (`:core:crypto`)

`CryptoVaultEngine.decryptAny` and `PharosVaultStream.decryptStream` detect `PHAR02` first and transparently fall back to buffered `ATEL01` decryption (capped at `128 MiB` in stream fallback):

```text
MAGIC("ATEL01", 6B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) |
SALT(32B) | IV(12B) | AES-256-GCM ciphertext + 16B tag
```

### `PHSTE1` suite backup (`:core:interop`)

`PharosSuiteBackupCodec` packs snapshots from one or more Pharos Suite apps into a single deterministic binary payload, wrapped inside a `PHAR02` envelope (`MIN_PASSPHRASE_LENGTH = 8`, `MAX_MODULES = 16`, `MAX_TOTAL_PAYLOAD_BYTES = 64 MiB`):

```text
Header (big-endian):
  MAGIC("PHSTE1", 6B) | VERSION(2B) | FLAGS(2B) | CREATED_AT_MS(8B) |
  SUITE_VERSION_LEN(2B) | SUITE_VERSION_UTF8 | MODULE_COUNT(4B)

Per module (sorted by appId):
  APP_ID_LEN(2B) | APP_ID_UTF8 | SCHEMA_VERSION(4B) | PAYLOAD_LEN(4B) |
  SHA256_DIGEST(32B) | PAYLOAD
```

`decryptSuiteVault` accepts `PHAR02` envelopes only and verifies every module's `SHA-256` digest before returning plaintext snapshots.

## Distribution flavors & isolation

Every `:app-*` module defines `flavorDimensions += 'distribution'` with two flavors:

| Flavor | Manifest network permissions | Target use |
| --- | --- | --- |
| `offline` | None (`INTERNET` and `ACCESS_NETWORK_STATE` absent) | Air-gapped devices, F-Droid, strictly local operation |
| `standard` | `INTERNET`, `ACCESS_NETWORK_STATE` (from `src/standard/AndroidManifest.xml`) | Opt-in E2EE cloud sync to user-selected storage |

Manifest isolation rules:

- Zero `:core:*` manifests declare any permissions.
- Zero `app-*/src/main/AndroidManifest.xml` files declare `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM` (enforced by `scripts/audit_i18n_and_manifests.ps1`).
- Only `app-*/src/standard/AndroidManifest.xml` adds `INTERNET` and `ACCESS_NETWORK_STATE`.
- All app modules set `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`.
- Shared `:core:sync` UI/codec types are currently linked via `implementation project(':core:sync')` across the app modules; because `:core:sync` declares zero manifest permissions, `offline` APKs cannot open network sockets at the Android OS level.

## Data flow

```mermaid
flowchart LR
    UI["App UI (:app-*)"] --> DESIGN["Design System (:core:design)"]
    UI --> COMMON["Shared Logic (:core:common)"]
    UI --> INTEROP["Deep Links & PHSTE1 (:core:interop)"]
    COMMON --> DB["Local Room DB / Android Providers"]
    INTEROP --> CRYPTO["Vault Engine (:core:crypto)"]
    COMMON --> CRYPTO
    CRYPTO --> SAF["SAF Export (.phvault / vCard)"]
    CRYPTO -->|"standard flavor network permission"| SYNC["E2EE Sync (:core:sync)"]
    SYNC --> ALLOW["HostAllowlist & PharosHttpClient"]
    ALLOW --> AUDIT["NetworkAuditLogger"]
    ALLOW --> CLOUD["User Cloud (GDrive / Yandex / WebDAV / Proton SAF)"]
```

## Build, R8 release configuration & signing

- Toolchain: JDK 17, AGP `8.12.3`, Kotlin `2.2.21`, KSP `2.2.21-2.0.5`, `compileSdk 36`, `targetSdk 36`, `minSdk 26`.
- All six app modules enable `minifyEnabled true` and `shrinkResources true` for `release` builds using `proguard-android-optimize.txt`, per-module `proguard-rules.pro` (source path scrubbing via `-renamesourcefileattribute SourceFile`, Room/ViewModel/provider keeps), and `:core:sync/consumer-rules.pro` (WorkManager and `SyncDatabase` keeps).
- Verified `offline` release unsigned APK sizes:

| Module | `offline` release APK (unsigned) |
| --- | --- |
| `:app-files` | `1.95 MB` |
| `:app-clock` | `2.13 MB` |
| `:app-dialer` | `2.30 MB` |
| `:app-notes` | `2.30 MB` |
| `:app-calendar` | `2.44 MB` |
| `:app-contacts` | `2.44 MB` |

- Reproducible signing reads `SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD` from the environment only; keystores live outside version control.
- Public OAuth Client IDs are injected at build time into `BuildConfig.PHAROS_GDRIVE_CLIENT_ID` and `BuildConfig.PHAROS_YANDEX_CLIENT_ID` (see [OAUTH_SETUP.md](OAUTH_SETUP.md)).

## Cross-cutting invariants

- **Zero telemetry**: no analytics, crash reporters, ad IDs, Firebase, or Google Play Services in any module.
- **Encrypted before transport**: `:core:sync` uploads ciphertext envelopes only (`PHAR02` snapshots at `pharos-sync/<appId>/snapshot.phvault`).
- **Least privilege & strict egress**: `HostAllowlist` permits only HTTPS to documented Google/Yandex endpoints and explicitly configured user WebDAV hosts (optional HTTP only for private RFC 1918 / loopback LAN addresses). `PharosHttpClient` disables automatic redirects and validates every manual hop (max 3).
- **Safe network audit logging**: `NetworkAuditLogger` records request metadata only — never tokens, passwords, authorization headers, or request/response bodies.
- **Single-source legal notices**: `SupportLinks` and `PharosAboutSupportSheet` display GPL-3.0-or-later §7(b) attribution to Pharos Team, the original repository URL (`https://github.com/team-ph4r0s/AtelierContacts`), and the voluntary support link (`https://app.lava.top/pharosteam`).
