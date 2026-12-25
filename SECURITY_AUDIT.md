# Security Audit & Architecture

## Scope

This document covers the PharosContacts / Pharos Suite security design: Android manifest boundaries, flavor isolation, encrypted vault format (`PHAR02` planned and `ATEL01` backward compatibility), key derivation, memory hygiene, backup exclusion, OAuth 2.0 PKCE without Play Services, and input parsing boundaries.

## Flavor and network boundaries

- **`offline` flavor**: `AndroidManifest.xml` declares zero network permissions (`INTERNET` and `ACCESS_NETWORK_STATE` are excluded). Release verification inspects the merged manifest to prevent accidental leakage via transitive dependencies.
- **`standard` flavor**: network permissions are limited to explicit, opt-in E2EE cloud sync endpoints configured by the user. Outbound sync operations are recorded in the local Network Audit Log (timestamp, destination host, operation type, payload size; no tokens or secrets logged).
- **Support link**: `https://app.lava.top/pharosteam` is opened via an explicit Android `ACTION_VIEW` intent with safe browser resolution. No application data is attached.
- **No third-party SDK telemetry**: no Firebase, Google Play Services, analytics, ad IDs, or remote crash reporters.

## Encrypted vault envelope

### Legacy / current compatibility (`ATEL01`)

The existing `CryptoVaultEngine` envelope layout is preserved for full backward decryption compatibility:

```text
ATEL01 | KDF id | 4-byte BE iterations (600,000) | 32-byte salt | 12-byte IV | AES-256-GCM ciphertext + 128-bit tag
```

- Cipher: `AES/GCM/NoPadding` with 256-bit key and 128-bit authentication tag.
- KDF: `PBKDF2-HMAC-SHA256`, 600,000 iterations, 32-byte cryptographic salt (`SecureRandom`).
- Authentication: the complete 55-byte header is bound as AES-GCM Additional Authenticated Data (AAD). Any tampering with magic bytes, KDF id, iteration count, salt, IV, or ciphertext fails authentication and raises `DecryptionAuthException`.

### Planned suite format (`PHAR02`, `.phvault`)

The next-generation container format extends `ATEL01` across all Pharos Suite apps:

```text
PHAR02 | version | suite module id | KDF id (Argon2id or PBKDF2-HMAC-SHA256) | KDF params | 32-byte salt | 12-byte IV | AES-256-GCM ciphertext + 128-bit tag
```

- Supports **Argon2id** as primary memory-hard KDF alongside **PBKDF2-HMAC-SHA256** (600,000+ iterations) for constrained environments or interoperability.
- Binds the full container header (including module id and KDF parameters) as AES-GCM AAD to prevent cross-module substitution, downgrade, or header tampering.
- Readers validate `PHAR02` first and transparently fall back to `ATEL01` for legacy backups. New writes in suite sync target `PHAR02` once the `:core:crypto` module lands.

## Memory and key hygiene

- Passwords enter crypto APIs as `CharArray` (never immutable `String`) and are overwritten with null chars inside `finally` blocks immediately after key derivation.
- Derived raw key bytes are cleared after initializing cipher instances where supported by JVM/Android providers.
- Release builds must never log passphrases, OAuth tokens, authorization codes, PKCE verifiers, or decrypted contact records.

## Data extraction and backup rules

- `DataExtractionRules` (Android 12+) and legacy `android:allowBackup="false"` / backup rules exclude private Room databases, encrypted preference stores, OAuth tokens, and cached vault artifacts from unencrypted Google Auto Backup and device-to-device transfer.
- Users move data explicitly through encrypted `.phvault` containers, E2EE cloud sync, or user-initiated vCard export via SAF.

## OAuth 2.0 PKCE without Play Services

- Google Drive (`drive.appdata` scope) and Yandex Disk (`cloud_api:disk.app_folder` scope) use **RFC 8252** native-app **Authorization Code + PKCE (S256)** via the system browser / Custom Tabs.
- No Google Play Services dependency is required.
- No `client_secret` is embedded in APK binaries; only public Client IDs are compiled into `BuildConfig` (see [docs/OAUTH_SETUP.md](docs/OAUTH_SETUP.md)).
- Access and refresh tokens are stored using Android Keystore-backed encryption and wiped cleanly on disconnect.
- TLS certificate validation uses platform defaults with strict HTTPS; cleartext HTTP is disabled (except loopback redirect handling during local OAuth callback where applicable).
- Nextcloud/WebDAV endpoints validate URL scheme (`https://` enforced unless user explicitly toggles a local LAN exception) and require credentials stored inside Keystore-backed storage.

## Input and storage boundaries

- **vCard**: payloads are capped at 4 MiB; line values escape RFC delimiters; parser matches exact property names without dynamic evaluation.
- **ContentResolver**: all queries and updates use parameterized selection placeholders (`?`) and argument arrays (`selectionArgs`).
- **Phone normalization**: numbers are normalized before E.164/suffix deduplication to avoid malformed comparisons.
- **Call recording (PharosDialer)**: disabled by default, requires explicit user activation and runtime permissions, and keeps audio strictly on user-controlled storage.

## Residual review items

1. Verify merged manifests for every `:app-*` `offline` flavor in CI to guarantee zero `INTERNET` / `ACCESS_NETWORK_STATE` permissions.
2. Audit `PHAR02` Argon2id parameters on minimum-spec devices (`minSdk 26`) to balance memory hardness and unlock latency.
3. Verify provider write and calendar sync flows on physical devices with explicit runtime grants prior to release tags.
4. Confirm release signing keys live strictly outside the repository (`signing/` is gitignored; CI reads GitHub Secrets).
