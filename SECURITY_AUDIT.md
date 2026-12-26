# Security Audit & Architecture

## Scope

This document covers the implemented security controls, build hardening, and known threat boundaries of **Pharos Suite v2.0.0** across all 12 Gradle modules (`settings.gradle`, `minSdk 26`, `targetSdk 36`, `compileSdk 36`):

- **Core modules (5)**: `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, `:core:interop`
- **App modules (7)**: `:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`

Repository: `https://github.com/team-ph4r0s/PharosSuite`  
Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (`@team-ph4r0s`, `@ph4r0s-team`)

## Flavor isolation and manifest boundaries

- **Core modules**: `:core:design`, `:core:common`, `:core:sync`, and `:core:interop` declare no Android permissions. `:core:crypto` declares local-only `USE_BIOMETRIC` and `USE_FINGERPRINT` (`maxSdkVersion="28"`) for `BiometricVaultHelper`.
- **Base app manifests**: all 7 `:app-*` `src/main/AndroidManifest.xml` files declare zero `INTERNET`, zero `ACCESS_NETWORK_STATE`, zero `USE_EXACT_ALARM`, and zero `MANAGE_EXTERNAL_STORAGE`.
- **`offline` flavor**: `src/offline/AndroidManifest.xml` removes transitive `INTERNET` and `ACCESS_NETWORK_STATE` (from `androidx.work:work-runtime`) via `tools:node="remove"`. `app-files/build.gradle` declares `jsch`, `smbj`, and `bcprov` solely under `standardImplementation`, so they are omitted completely from `offline` APKs.
- **`standard` flavor**: adds `INTERNET` and `ACCESS_NETWORK_STATE` via `src/standard/AndroidManifest.xml` strictly for user-initiated or user-enabled actions (E2EE cloud sync, remote file server connections in `PharosFiles`, and opt-in GitHub Releases update checks).
- **`FileProvider` scoping**: 6 apps (`:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-files`) declare non-exported `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`, `android:grantUriPermissions="true"`). `:app-clock` declares no `FileProvider`.
- **No third-party telemetry**: zero Firebase, Google Play Services, analytics SDKs, advertising IDs, or crash-reporting SDKs in either edition.
- **External support link**: `https://app.lava.top/pharosteam` opens only on an explicit tap in the system browser with no app data attached.

## Encrypted storage and vault formats (`:core:crypto`)

### `PHAR02` streaming vault (`PharosVaultStream`)

```text
MAGIC("PHAR02", 6B) | VERSION(0x02, 1B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)
```

- **Header and minimum container bounds**: 60-byte big-endian header. Each chunk is framed as `length(4B BE) || ciphertext + 16-byte GCM tag` (80 bytes for an empty framed `PHAR02` chunk; legacy `ATEL01` enforces a **71-byte** minimum valid container: 55-byte header + 16-byte tag).
- **Cipher and KDF**: `AES/GCM/NoPadding` with a 256-bit key and 128-bit authentication tag. Key derivation uses `PBKDF2WithHmacSHA256` (KDF ID `0x01`), defaulting to `600,000` iterations (validated range `100,000..2,000,000`) with a 32-byte `SecureRandom` salt.
- **Chunked nonce and AAD binding**: default chunk size is `65,536` bytes (validated range `1,024..4 MiB`). Chunk nonce is `baseNonce XOR bigEndian(chunkIndex)` (bytes `4..11`). AAD binds `headerBytes(60B) || chunkIndex(8B BE) || isFinal(1B)`. Header edits, chunk reordering, truncation, or tampering fail GCM verification and throw `DecryptionAuthException`.
- **Raw master-key variant (`PHRK01`)**: 55-byte header (`MAGIC("PHRK01", 6B) | VERSION(0x01, 1B) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)`) deriving per-file subkeys via HMAC-SHA256 with domain label `pharos-raw-v1` and optional associated context.
- **Atomic write-after-encrypt on export**: export flows encrypt into a temporary output/stream and finalize/commit only after encryption succeeds, preventing truncated plaintext or partial vault files from overwriting targets. Decryption callers must similarly write to a temp sink and discard on `DecryptionAuthException`.

### Legacy `ATEL01` read compatibility (`CryptoVaultEngine`)

```text
MAGIC("ATEL01", 6B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) | SALT(32B) | IV(12B) | AES-256-GCM ciphertext + 128-bit tag
```

- 55-byte header bound in full as AES-GCM AAD, minimum valid container length **71 bytes** (`HEADER_BYTES + TAG_BYTES`).
- `CryptoVaultEngine.decryptAny` and `PharosVaultStream.decryptStream` detect `PHAR02` first and transparently fall back to buffered `ATEL01` decryption (capped at `64 MiB` via `MAX_LEGACY_ATEL01_BYTES` on stream fallback).

### Keystore, biometrics, file I/O, and memory hygiene

- **Memory hygiene**: passphrases are accepted as `CharArray` and overwritten with `'\u0000'` in `finally` blocks. `PBEKeySpec.clearPassword()`, derived keys, salts, nonces, headers, and temporary buffers (`WipableByteArrayOutputStream`) are zeroed in `finally` blocks.
- **`KeystoreKeyManager`**: maintains a non-exportable 256-bit `AES/GCM/NoPadding` master key in `AndroidKeyStore` (alias `team.pharos.vault.master_key`), preferring StrongBox on API 28+ with automatic fallback, randomized encryption enforced, and caller-supplied AAD. Output format: `version(1B) || ivLen(1B) || iv || ciphertext+tag`.
- **`BiometricVaultHelper`**: platform `BiometricManager` / `BiometricPrompt` (API 29+/28+) with `FingerprintManager` fallback on API 28; reports `UNSUPPORTED` below API 28.
- **`VaultFileManager`**: wraps SAF `ContentResolver` streams; caps in-memory reads at `64 MiB` (`MAX_MEMORY_VAULT_BYTES`), emits `PHAR02` on `writeEncryptedStream`, and reads both `PHAR02` and `ATEL01`.

## Interop and suite backups (`:core:interop`)

- **Deep-link validation (`PharosDeepLink` / `PharosDeepLinkParser`)**:
  - Accepts `pharos://<app>/<path>` and `pharos-<app>://<path>` across all 7 apps.
  - Enforces `MAX_URI_LENGTH = 512` and `MAX_PARAM_LENGTH = 256`.
  - Rejects control characters (`\u0000..\u001F`, `\u007F`), URL fragments (`#`), multi-segment paths, malformed URL encoding, duplicate query keys, and invalid integer `day` parameters.
  - Rejects leading `/` or `\`, any `\` or `:`, and `..` segments for `:app-files` relative paths.
- **Suite backup codec (`PharosSuiteBackupCodec`)**:
  - Binary `PHSTE1` plaintext layout (format version `1`, flags `0`, big-endian) carrying timestamp, strict UTF-8 `suiteVersion` (max `128` bytes), module count (`0..16`), and modules sorted by `appId` with `schemaVersion`, `payloadLen`, 32-byte `SHA-256` digest, and payload.
  - Enforces control-character rejection, `MAX_TOTAL_PAYLOAD_BYTES = 64 MiB`, strict UTF-8 decoding (`CodingErrorAction.REPORT`), unique non-blank `appId`s, constant-time `MessageDigest.isEqual` digest checks, zero trailing bytes, and zeroing of internal buffers on growth and completion.
  - `encryptSuiteVault` enforces `MIN_PASSPHRASE_LENGTH = 8` and wraps `PHSTE1` inside `PHAR02`. `decryptSuiteVault` accepts `PHAR02` only.

## Sync engine, audit logging, OAuth, and update checks (`:core:sync`)

- **Outbound gateway (`PharosHttpClient`)**: blocks requests unless consent returns `true` (default `false`); validates hosts against `HostAllowlist` initially and on every redirect hop; disables automatic redirects (`MAX_REDIRECTS = 3`); strips `Authorization`, `Cookie`, and `Proxy-Authorization` on cross-origin redirects; enforces `HttpsURLConnection` (plaintext `http://` disallowed unless explicit local LAN flag permits `localhost`, `127.0.0.1`, or RFC 1918 IPv4); rejects CR/LF header injection; enforces `CONNECT_TIMEOUT_MS = 20,000`, `READ_TIMEOUT_MS = 60,000`, and `MAX_RESPONSE_BYTES = 64 MiB`.
- **Host allowlist & path traversal rejection**: allows only documented Google OAuth/Drive hosts, Yandex OAuth/Disk hosts (`*.disk.yandex.net` / `*.yandex.net` scoped to `YANDEX_DISK`), and user-registered WebDAV hosts. Rejects URL userinfo, encoded dot segments (`%2e` / `%2E`), unexpected query strings, and URL fragments on sync paths.
- **HLC & merge hardening**: `HybridLogicalClock` enforces a **24-hour future skew guard** against malformed or adversarial remote timestamps. Conflict forks run non-mutatingly without overwriting local state in place.
- **SAF orphan cleanup**: aborted or failed SAF writes clean up orphaned temporary documents rather than leaving stray artifacts in user storage.
- **Audit log secret redaction (`NetworkAuditLogger` & `PersistentNetworkAudit`)**: thread-safe ring buffer (`DEFAULT_MAX_ENTRIES = 500`) persisted with secret redaction, recording timestamp, HTTP method, lowercase host, sanitized path (query strings, fragments, and sensitive matrix parameters stripped), byte counts, status code, duration, provider type, blocked flag, and brief error note (capped at 240 chars). Headers, cookies, tokens, OAuth codes, passwords, and bodies are never logged.
- **OAuth 2.0 PKCE without Play Services (`PharosOAuthManager`, `PkceUtils`, `KeystoreOAuthTokenStore`)**:
  - HTTPS-only authorization and token endpoints; RFC 8252 Custom Tabs flow with `ACTION_VIEW` fallback; 32-byte `SecureRandom` verifier (`S256`) and 128-bit `state` verified with `MessageDigest.isEqual`.
  - No embedded `client_secret`; public Client IDs come from build-time `BuildConfig` (`PHAROS_GDRIVE_CLIENT_ID`, `PHAROS_YANDEX_CLIENT_ID`).
  - Callback parsing rejects duplicate query keys; token responses are capped at `64 KiB` and parsed by a bounded JSON reader (`MAX_DEPTH = 8`); raw token response byte buffers are wiped after parsing; `PendingAuthRequest.toString()` and `OAuthTokens.toString()` redact secrets.
  - `KeystoreOAuthTokenStore` encrypts tokens in `MODE_PRIVATE` `SharedPreferences` via `KeystoreKeyManager` with `providerKey` bound as AAD; invalidates cleanly when Keystore keys are rotated/invalidated and removes entries on disconnect.
  - Minimal scopes: Google Drive `drive.appdata`, Yandex Disk `cloud_api:disk.app_folder`. Proton Drive uses the local Android SAF bridge (`ProtonDriveSafBridge`) with no direct API calls.
- **Update checker (`GitHubReleaseUpdateChecker`)**: disabled completely in `offline` builds. In `standard`, performs unauthenticated HTTPS GET requests to `api.github.com` with redirects disabled, bounded response reads, static headers (zero PII/device IDs), configurable interval (default 7 days, up to 30 days, manual, or off), and logs attempts through `NetworkAuditLogger` / `PersistentNetworkAudit`.

## Per-app security controls

- **PharosFiles (`:app-files`)**:
  - Zero `MANAGE_EXTERNAL_STORAGE`.
  - `offline` builds omit `com.github.mwiede:jsch:2.28.10`, `com.hierynomus:smbj:0.15.0`, and `org.bouncycastle:bcprov-jdk18on:1.87` completely via `standardImplementation`.
  - `ArchiveEngine`: pre-canonical symlink check and canonical directory containment (`resolveSafeDestination`) blocking Zip-Slip traversal, null bytes, backslashes, drive prefixes, and `.`/`..` segments; rejects TAR symlinks (`'2'`), hardlinks (`'1'`), and unsupported entry types; enforces `MAX_ENTRIES = 1,000` and `MAX_UNCOMPRESSED_BYTES = 64 MiB` bomb guard across ZIP, TAR, and `.phvault` operations; performs safe staging cleanup on failure/cancel. `.phvault` wraps ZIP streams inside `PHAR02` (`MIN_PASSPHRASE_LENGTH = 8`).
  - Remote transports (`standard` only): WebDAV strips UTF-8 BOM, disables XXE/external entity resolution, and strips untrusted `Destination` headers; FTPS enforces fail-closed TLS verification; SFTP supports SSH key auth with TOFU host key verification; passphrases stay in `CharArray` buffers and are wiped after use.
  - `FileChecksumEngine` computes streaming `SHA-256` and `SHA-512` digests with an `8 KiB` buffer.
- **PharosMessages (`:app-messages`)**:
  - Strictly local SMS/MMS storage; declares default SMS/MMS permissions (`SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE`) with `FOREGROUND_SERVICE` and `SystemForegroundService` removed.
  - `SpamFilterEngine` applies local rules and quarantine with zero external lookups.
  - `OtpExtractor` extracts one-time codes strictly on-device.
  - `LinkSafetyInspector` parses and flags suspicious URLs offline with zero automatic HTTP fetches or link-preview requests.
  - Lock-screen notification previews redact sensitive message contents.
- **PharosNotes (`:app-notes`)**:
  - `LockedNoteCrypto` encrypts/decrypts locked note bodies with `PHAR02` (`MIN_PASSPHRASE_LENGTH = 4`), strict UTF-8 decoding, and passphrase/plaintext zeroing in `finally`.
  - `NoteAttachmentHelper.copyPhotoStrippingExif` restricts source schemes to `content://` or `android.resource://`, caps input at `16 MiB`, validates bounds before decode, applies EXIF orientation, flattens alpha onto white, and re-encodes fresh JPEG (stripping EXIF/GPS metadata).
  - `NoteExportEngine.exportHtml` emits a strict CSP (`default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none';`), escapes HTML text/attributes, and restricts link schemes to `https://`, `http://`, and `mailto:`. ZIP export skips locked notes and caps at `500` notes / `16 MiB`.
- **PharosCalendar (`:app-calendar`)**:
  - Declares `READ_CALENDAR` (no `WRITE_CALENDAR`), `READ_CONTACTS`, and `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`).
  - `IcsCodec` enforces `MAX_ICS_BYTES = 4 MiB` on parse and serialize; temporary `.ics` export files are cleaned up after share/completion.
  - `CalendarWidgetUpdater` avoids exposing sensitive details in widget state when restricted and shares exports only via non-exported `FileProvider`.
- **PharosDialer (`:app-dialer`)**:
  - Call recording defaults to `AutoRecordMode.OFF`; uses a 3-tier capability model (`TIER_1_NATIVE`, `TIER_2_SHIZUKU`, `TIER_3_ROOT_VOICE_CALL`) via `PrivilegedTierDetector` without bundling a third-party Shizuku SDK.
  - `EncryptedRecordingStore` seals completed recordings as local encrypted containers using a 32-byte random master key wrapped by `KeystoreKeyManager`.
- **PharosContacts (`:app-contacts`)**:
  - `VCardParser` / `VCardSerializer` cap payloads at `4 MiB`; compact QR vCards cap at `400` bytes.
  - Photo import restricts URI schemes to `content://` / `file://`, caps input at `16 MiB`, downscales to max `512 px`, applies EXIF orientation, and re-encodes JPEG (`quality = 85`) to drop original EXIF metadata.
- **PharosClock (`:app-clock`)**:
  - Uses `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`), `AlarmRingingService` (`foregroundServiceType="mediaPlayback"`), and no `FileProvider`.

## Build and APK hardening

- **Dependency metadata stripped**: all 7 `:app-*` `build.gradle` files set `dependenciesInfo { includeInApk = false; includeInBundle = false }`.
- **Backup exclusion**: all 7 apps set `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`, excluding `root`, `database`, `sharedpref`, `file`, and `external` domains from cloud backup and device transfer.
- **Foreground service minimization**: `FOREGROUND_SERVICE` and `androidx.work.impl.foreground.SystemForegroundService` are stripped via `tools:node="remove"` from the 5 non-FGS apps (`:app-contacts`, `:app-calendar`, `:app-notes`, `:app-files`, `:app-messages`). Only `:app-dialer` (`CallRecordingForegroundService`, `microphone`) and `:app-clock` (`AlarmRingingService`, `mediaPlayback`) retain scoped foreground services.
- **R8 & resource shrinking**: all 7 `:app-*` `release` builds enable `minifyEnabled true` and `shrinkResources true` with `proguard-android-optimize.txt` and per-app ProGuard rules.
- **Debug-only StrictMode**: `PharosStrictMode.installIfDebug(BuildConfig.DEBUG)` enables log-only (`penaltyLog()`) thread and VM checks in debug builds and returns immediately in release builds.
- **Release signing**: credentials load strictly from environment variables (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Official RSA-4096 release signing certificate SHA-256 fingerprint:
  `C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED`

## Threat boundaries and known limitations

- **Rooted or compromised device**: an attacker with root privileges, kernel access, or active accessibility/screen-capture abuse can inspect decrypted data in memory or on screen. Software-level vault encryption does not protect against a compromised OS.
- **OS call-audio restrictions**: Android OEMs and API levels restrict capturing the remote party's voice stream during calls. `PharosDialer` surfaces honest tier capability states rather than claiming universal recording support.
- **Compromised or weak passphrase**: `PBKDF2WithHmacSHA256` (`600,000` iterations) raises offline brute-force cost, but weak user passphrases remain guessable. Argon2id is not currently implemented.
- **Residual verification items**:
  1. Verify merged `offline` APKs in CI (`aapt2 dump permissions`) across all 7 apps to confirm zero transitive network permissions.
  2. Benchmark `PHAR02` PBKDF2 unlock latency on minimum-spec (`minSdk 26`) devices and evaluate adding an optional Argon2id KDF ID in a future container version.
  3. Re-test runtime-permission flows (contacts, SMS/MMS, call log, microphone/call recording, calendar, exact alarms) on physical hardware prior to release tags.
