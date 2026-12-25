# Pharos Suite Architecture

## Overview

PharosContacts is expanding into the **Pharos Suite** monorepo: six focused Android applications sharing common `:core:*` libraries for cryptography, local storage conventions, design system tokens, vCard portability, and optional E2EE cloud sync.

```text
Pharos Suite Monorepo
├── core/
│   ├── :core:common     models, normalization, transliteration, result types
│   ├── :core:crypto     PHAR02 / ATEL01 vault engine, Argon2id & PBKDF2, CharArray hygiene
│   ├── :core:design     shared Compose theme palettes, typography, haptics, legal/support UI
│   ├── :core:storage    Room helpers, SAF bridges, DataExtractionRules templates
│   └── :core:sync       standard-flavor only: OAuth 2.0 PKCE, GDrive appData, Yandex app:/,
│                        WebDAV/Nextcloud client, Network Audit Log
├── app-contacts/        PharosContacts (address book, cleanup, duplicates, birthdays, vCard)
├── app-dialer/          PharosDialer (T9, call log, SIM routing, 3-tier call recording)
├── app-calendar/        PharosCalendar (offline events, recurrence, birthday sync markers)
├── app-notes/           PharosNotes (local plain/Markdown notes, E2EE vault snapshots)
├── app-clock/           PharosClock (alarms, timers, stopwatch, world clock)
├── app-files/           PharosFiles (local browser, .phvault archive inspection)
├── docs/                architecture, OAuth setup, visual assets
└── fastlane/            store metadata (en-US, ru-RU)
```

> Migration note: the current repository baseline holds the single-module `:app` (`team.pharos.ateliercontacts`) with `core/`, `data/`, and `ui/` packages. Wave-by-wave modularization extracts those shared components into `:core:*` and splits out the six `:app-*` modules while preserving `ATEL01` backup compatibility.

## Distribution flavors

Each `:app-*` module targets two product flavors:

| Flavor | Network permissions | `:core:sync` dependency | Target use |
| --- | --- | --- | --- |
| `offline` | None (no `INTERNET`, no `ACCESS_NETWORK_STATE`) | Excluded | F-Droid, air-gapped devices, strictly local operation |
| `standard` | Opt-in sync only | Included | E2EE backup & sync to user-selected cloud storage |

Flavor separation is enforced at Gradle dependency and manifest levels. Merged manifests for `offline` builds are checked to confirm zero network permissions.

## Data flow

```mermaid
flowchart LR
    UI["App UI (:app-*)"] --> CORE["Shared Logic (:core:common)"]
    CORE --> DB["Local Room DB / Android Providers"]
    CORE --> CRYPTO["Vault Engine (:core:crypto)"]
    CRYPTO --> SAF["SAF Export (.phvault / vCard)"]
    CRYPTO -->|"standard flavor only"| SYNC["E2EE Sync (:core:sync)"]
    SYNC --> AUDIT["Network Audit Log"]
    SYNC --> CLOUD["User Cloud (GDrive / Yandex / WebDAV)"]
```

## Key cross-cutting invariants

- **Zero telemetry**: no analytics, crash reporters, ad IDs, Firebase, or Google Play Services in any module.
- **Encrypted before transport**: `:core:sync` receives ciphertext envelopes only (`PHAR02` / `ATEL01`).
- **Least privilege**: OAuth requests only `drive.appdata` or `cloud_api:disk.app_folder`.
- **Single-source legal notices**: About screens across all six apps display GPL-3.0-or-later §7(b) attribution to Pharos Team, the original repository URL, and the optional support link (`https://app.lava.top/pharosteam`).
- **Reproducible signing**: release builds read `SIGNING_*` environment variables only; keystores live outside version control.
