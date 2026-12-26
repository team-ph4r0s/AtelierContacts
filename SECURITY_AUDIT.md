# Security Audit & Architecture

## Scope

This document reflects the implemented security architecture of the 11-module Pharos Suite (`settings.gradle`, `minSdk 26`, `targetSdk 36`, `compileSdk 36`):

- **Core modules (5)**: `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, `:core:interop`
- **App modules (6)**: `:app-contacts`, `:app-dialer`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`

Source repository: `https://github.com/team-ph4r0s/AtelierContacts`.

## Flavor isolation and manifest boundaries

- **Minimal permissions in core modules**: `:core:design`, `:core:common`, `:core:sync`, and `:core:interop` `src/main/AndroidManifest.xml` files declare no permissions. `:core:crypto` declares local-only `USE_BIOMETRIC` and `USE_FINGERPRINT` (`maxSdkVersion="28"`) required by `BiometricVaultHelper` for device-local biometric unlock.
- **Zero restricted permissions in base app manifests**: all 6 `:app-*` `src/main/AndroidManifest.xml` files declare zero `INTERNET`, zero `ACCESS_NETWORK_STATE`, zero `USE_EXACT_ALARM`, and zero `MANAGE_EXTERNAL_STORAGE`.
- **`offline` flavor**: `src/offline/AndroidManifest.xml` explicitly removes transitive `ACCESS_NETWORK_STATE` (from `androidx.work:work-runtime`) and `INTERNET` via `tools:node="remove"`. Merged offline APKs are verified with `scripts/verify_release_apks.ps1` (`aapt2 dump permissions`) to guarantee zero network permissions.
- **`standard` flavor**: adds `INTERNET` and `ACCESS_NETWORK_STATE` via `src/standard/AndroidManifest.xml` solely for explicit, opt-in E2EE cloud sync.
- **`FileProvider` scoping**: `:app-contacts`, `:app-dialer`, `:app-calendar`, `:app-notes`, and `:app-files` register `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`) with `android:exported="false"` and `android:grantUriPermissions="true"`. `:app-clock` declares no `FileProvider`.
- **No third-party telemetry**: zero Firebase, Google Play Services, analytics SDKs, advertising IDs, or remote crash reporters.
- **External support link**: `SupportLinks.DONATION_URL` (`https://app.lava.top/pharosteam`) opens only after an explicit user tap in an external browser; no application data is attached.

## Encrypted storage and vault formats (`:core:crypto`)

### `PHAR02` streaming vault (`PharosVaultStream`)

```text
MAGIC("PHAR02", 6B) | VERSION(0x02, 1B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)
```

- **Header**: 60 bytes, big-endian integers.
- **Cipher**: `AES/GCM/NoPadding`, 256-bit key, 128-bit authentication tag.
- **KDF**: `PBKDF2WithHmacSHA256` (KDF ID `0x01`), default `600,000` iterations (validated range `100,000..2,000,000`), 32-byte `SecureRandom` salt. Argon2id is not currently implemented.
- **Chunk framing**: default chunk size `65,536` bytes (validated range `1,024..4 MiB`). Each chunk is encoded as `length(4B BE) || ciphertext + 16-byte tag`.
- **Per-chunk nonce & AAD**: nonce is `baseNonce XOR bigEndian(chunkIndex)` (bytes `4..11`); AAD binds `headerBytes(60B) || chunkIndex(8B BE) || isFinal(1B)`. Tampering, truncation, reordering, or header modification fails GCM verification and throws `DecryptionAuthException`.
- **Incremental output warning**: because chunks authenticate as they are read, callers must write decrypted output to a temporary sink and discard it if `DecryptionAuthException` is thrown.

### Legacy `ATEL01` compatibility (`CryptoVaultEngine`)

```text
MAGIC("ATEL01", 6B) | KDF_ID(0x01, 1B) | ITERATIONS(4B BE) | SALT(32B) | IV(12B) | AES-256-GCM ciphertext + 128-bit tag
```

- **Header**: 55 bytes, bound in full as AES-GCM AAD.
- **Cipher & KDF**: `AES/GCM/NoPadding` (256-bit key, 128-bit tag), `PBKDF2WithHmacSHA256` (default `600,000` iterations, validated range `100,000..2,000,000`, 32-byte salt).
- **Backward compatibility**: `CryptoVaultEngine.decryptAny` and `PharosVaultStream.decryptStream` check for `PHAR02` first and transparently fall back to buffered `ATEL01` decryption (capped at `128 MiB` in stream fallback).

### Keystore, biometrics, file I/O, and memory hygiene

- **Memory hygiene**: passphrases enter crypto APIs as `CharArray` and are overwritten with `'\u0000'` in `finally` blocks. `PBEKeySpec.clearPassword()`, derived key bytes, salts, base nonces, AAD buffers, and temporary plaintext/ciphertext buffers are zeroed in `finally` blocks.
- **`KeystoreKeyManager`**: manages a non-exportable 256-bit `AES/GCM/NoPadding` key in `AndroidKeyStore` (default alias `team.pharos.vault.master_key`), preferring StrongBox on API 28+ with automatic fallback when unavailable, enforcing `setRandomizedEncryptionRequired(true)`, and supporting caller-supplied AAD. Output format: `version(1B) || ivLen(1B) || iv || ciphertext+tag`.
- **`BiometricVaultHelper`**: uses platform `BiometricManager` / `BiometricPrompt` (API 29+/28+) with `BIOMETRIC_STRONG | BIOMETRIC_WEAK` on API 30+ and a `FingerprintManager` availability check on API 28; reports `UNSUPPORTED` below API 28.
- **`VaultFileManager`**: wraps SAF `ContentResolver` streams. `readEncrypted` bounds in-memory reads to `64 MiB` (`MAX_MEMORY_VAULT_BYTES`) and accepts both `PHAR02` and `ATEL01`. `writeEncryptedStream` emits `PHAR02` and `readEncryptedStream` accepts both `PHAR02` and `ATEL01`; the legacy buffered `writeEncrypted` method still invokes `CryptoVaultEngine.encrypt` (`ATEL01`).

## Interop and suite backups (`:core:interop`)

- **Deep-link validation (`PharosDeepLink` / `PharosDeepLinkParser`)**:
  - Accepts unified `pharos://<app>/<path>` and per-app `pharos-<app>://<path>` schemes for the 6 suite apps.
  - Enforces `MAX_URI_LENGTH = 512` and `MAX_PARAM_LENGTH = 256`.
  - Rejects control characters (`\u0000..\u001F`, `\u007F`), URL fragments (`#`), multi-segment paths, malformed URL encoding, duplicate query keys, and invalid integer `day` parameters.
  - For `:app-files` (`browse`), `isSafeRelativePath` rejects leading `/` or `\`, any `\` or `:`, and `..` path segments.
- **Suite backup codec (`PharosSuiteBackupCodec`)**:
  - Binary `PHSTE1` plaintext layout (format version `1`, flags `0`, big-endian): header with timestamp, strict UTF-8 `suiteVersion` (max `128` bytes), and module count (`0..16`), followed by modules sorted by `appId` with `schemaVersion`, `payloadLen`, 32-byte `SHA-256` digest, and payload.
  - Enforces `MAX_TOTAL_PAYLOAD_BYTES = 64 MiB`, strict UTF-8 decoding (`CodingErrorAction.REPORT`), unique non-blank `appId`s, constant-time `MessageDigest.isEqual` digest verification, and zero trailing bytes.
  - `encryptSuiteVault` requires `MIN_PASSPHRASE_LENGTH = 8` and wraps the `PHSTE1` payload inside a `PHAR02` envelope via `PharosVaultStream`. `decryptSuiteVault` accepts `PHAR02` envelopes only.

## Sync transport, allowlist, audit log, and OAuth (`:core:sync`)

- **Outbound gateway (`PharosHttpClient`)**:
  - Single network gateway for sync. Blocks outbound calls unless `consentProvider()` returns `true` (default `false`) and validates URLs against `HostAllowlist` before opening a connection and on every redirect hop.
  - Disables automatic redirects (`instanceFollowRedirects = false`), enforces `MAX_REDIRECTS = 3`, and strips `Authorization`, `Cookie`, and `Proxy-Authorization` headers on cross-origin redirects.
  - Verifies TLS connections negotiate `HttpsURLConnection`, rejects CR/LF in header names/values, validates HTTP method tokens, and enforces `CONNECT_TIMEOUT_MS = 20,000`, `READ_TIMEOUT_MS = 60,000`, and `MAX_RESPONSE_BYTES = 64 MiB`.
- **Host allowlist (`HostAllowlist`)**:
  - Allows documented HTTPS hosts for Google OAuth/Drive (`accounts.google.com`, `oauth2.googleapis.com`, `www.googleapis.com`), Yandex OAuth/Disk (`oauth.yandex.com`, `oauth.yandex.ru`, `cloud-api.yandex.net`, `uploader.disk.yandex.net`, `downloader.disk.yandex.net`, `webdav.yandex.ru`, plus dynamic `*.disk.yandex.net` / `*.yandex.net` scoped to `YANDEX_DISK`), and explicitly registered custom WebDAV hosts.
  - Rejects URL userinfo, invalid host syntax, and plaintext `http://` unless `allowInsecureLocalLan` is enabled and the host is `localhost`, `127.0.0.1`, or an RFC 1918 IPv4 address (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`).
- **Network audit log (`NetworkAuditLogger`)**:
  - Thread-safe ring buffer (`DEFAULT_MAX_ENTRIES = 500`) with optional persistence callback recording timestamp, method, lowercase host, sanitized path (query strings, fragments, and sensitive matrix parameters stripped), request/response byte counts, status code, duration, provider type, blocked flag, and error class/note (capped at 240 chars).
  - Never records headers, cookies, tokens, OAuth codes, or payloads.
- **RFC 8252 OAuth 2.0 PKCE without Play Services (`PharosOAuthManager`, `PkceUtils`, `KeystoreOAuthTokenStore`)**:
  - Authorization Code + PKCE (`S256`) launched via Android Custom Tabs with `Intent.ACTION_VIEW` fallback; HTTPS required on authorization and token endpoints.
  - 32-byte `SecureRandom` verifier (validated range `32..96` bytes -> `43..128` Base64url chars) and 128-bit `state` verified via constant-time `MessageDigest.isEqual`.
  - Zero embedded `client_secret`; public Client IDs are injected at build time via `BuildConfig` (`PHAROS_GDRIVE_CLIENT_ID`, `PHAROS_YANDEX_CLIENT_ID`).
  - Callback parsing rejects duplicate query keys; token responses are capped at `64 KiB` and parsed by a bounded pure-Kotlin JSON reader (`MAX_DEPTH = 8`). `PendingAuthRequest.toString()` and `OAuthTokens.toString()` redact secret fields.
  - `KeystoreOAuthTokenStore` encrypts token JSON in `MODE_PRIVATE` `SharedPreferences` (`pharos_oauth_tokens`) via `KeystoreKeyManager` with `providerKey` bound as AAD; entries are removed on disconnect.
  - Minimal provider scopes: Google Drive `https://www.googleapis.com/auth/drive.appdata`, Yandex Disk `cloud_api:disk.app_folder`. Proton Drive integration uses Android's local SAF bridge (`ProtonDriveSafBridge`) without direct calls to Proton servers.

## Per-app security boundaries

- **PharosDialer (`:app-dialer`)**:
  - Call recording defaults to `AutoRecordMode.OFF` and requires explicit user activation and runtime permissions.
  - Implements a 3-tier capability model (`TIER_1_NATIVE`, `TIER_2_SHIZUKU`, `TIER_3_ROOT_VOICE_CALL`) via `PrivilegedTierDetector` without bundling a third-party Shizuku SDK dependency (reports honest permission/capability state).
  - `EncryptedRecordingStore` seals completed recordings as `PHAR02` `.phrec` containers under `filesDir/recordings/` using a 32-byte random master key wrapped by `KeystoreKeyManager`. Raw key material is not stored in plaintext preferences.
- **PharosContacts (`:app-contacts`)**:
  - `VCardParser` and `VCardSerializer` cap payloads at `MAX_VCARD_BYTES = 4 MiB`; compact QR vCards cap at `400` bytes.
  - Contact photo processing (`ContactEditorScreen.kt`) restricts source URI schemes to `content://` or `file://`, caps raw input at `16 MiB`, decodes downscaled to max `512 px`, applies EXIF orientation, and re-encodes as fresh JPEG (`quality = 85`) to drop original EXIF metadata.
- **PharosCalendar (`:app-calendar`)**:
  - `IcsCodec` enforces `MAX_ICS_BYTES = 4 MiB` on both parse and serialize.
  - Uses `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`). Exports share through non-exported `FileProvider`.
- **PharosNotes (`:app-notes`)**:
  - `LockedNoteCrypto` encrypts/decrypts locked note bodies with `PharosVaultStream` (`PHAR02`, `MIN_PASSPHRASE_LENGTH = 4`), strict UTF-8 decoding on decrypt, and zeroing of passphrase and plaintext buffers in `finally`.
  - `NoteAttachmentHelper.copyPhotoStrippingExif` restricts source URI schemes to `content://` or `android.resource://`, caps input at `16 MiB`, checks image bounds before decoding, applies EXIF orientation, flattens alpha onto white, and re-encodes JPEG (stripping EXIF/GPS/camera metadata). Raw source bytes are never copied.
  - `NoteExportEngine.exportHtml` emits a strict `Content-Security-Policy` (`default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none';`), HTML-entity escapes all text/attributes (`&`, `<`, `>`, `"`, `'`), and restricts inline link schemes to `https://`, `http://`, and `mailto:`. ZIP export skips locked/encrypted notes and enforces `MAX_ZIP_NOTES = 500` and `MAX_ZIP_BYTES = 16 MiB`.
- **PharosClock (`:app-clock`)**:
  - Declares `SCHEDULE_EXACT_ALARM` only (zero `USE_EXACT_ALARM`), zero `INTERNET` / `ACCESS_NETWORK_STATE`, and no `FileProvider`.
- **PharosFiles (`:app-files`)**:
  - Declares zero `MANAGE_EXTERNAL_STORAGE`.
  - `ArchiveEngine.resolveSafeDestination` enforces canonical directory containment against Zip-Slip traversal, rejecting empty names, null bytes, backslashes, leading `/`, Windows drive prefixes, `.`/`..` segments, and escaping canonical paths.
  - `ArchiveEngine.extractTar` rejects symlink (`'2'`), hardlink (`'1'`), and unsupported TAR entry types.
  - Enforces `MAX_ENTRIES = 1,000` and `MAX_UNCOMPRESSED_BYTES = 64 MiB` cumulative bomb guard across ZIP, TAR, and `.phvault` archive operations. `.phvault` archives wrap ZIP streams inside `PHAR02` (`MIN_PASSPHRASE_LENGTH = 8`).
  - `FileChecksumEngine` computes streaming `SHA-256` and `SHA-512` digests with an `8 KiB` buffer.

## Build hardening, runtime checks, and backup exclusion

- **R8 minification and resource shrinking**: all 6 `:app-*` `release` build types enable `minifyEnabled true` and `shrinkResources true` with `proguard-android-optimize.txt` and per-app `proguard-rules.pro`.
- **Debug-only StrictMode**: `PharosStrictMode.installIfDebug(BuildConfig.DEBUG)` is called from `MainActivity` in all 6 apps. In debug builds it installs log-only (`penaltyLog()`, never `penaltyDeath()`) thread policies (`detectAll()`) and VM policies (leaked SQLite objects, leaked closables, Activity leaks, `file://` URI exposure). In release builds it returns immediately.
- **Backup and device-transfer exclusion**: all 6 apps declare `android:allowBackup="false"`, `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`. Both XML configs exclude `root`, `database`, `sharedpref`, `file`, and `external` domains from cloud backup and device transfer.
- **Release signing**: Gradle reads release signing credentials exclusively from environment variables (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Local `signing/` is gitignored and unreferenced by source code.

## Residual verification items

1. Inspect merged `offline` flavor APKs/manifests in CI for every `:app-*` module to confirm zero transitive `INTERNET` or `ACCESS_NETWORK_STATE` permissions.
2. Benchmark `PHAR02` PBKDF2 (`600,000` iterations) unlock latency on minimum-spec (`minSdk 26`) hardware, and evaluate whether to add an optional Argon2id KDF ID in a future format revision.
3. Verify runtime-permission flows (contacts, call log, microphone/call recording, calendar providers, and exact-alarm settings) on physical devices before release tags.
