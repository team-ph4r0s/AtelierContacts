# Security Audit & Architecture

## Scope

This document covers the implemented security controls, build hardening, and known threat boundaries of **Pharos Suite v2.2.0** (`versionCode 4`, `versionName 2.2.0`) across all 13 Gradle modules (`settings.gradle`, `minSdk 26`, `targetSdk 36`, `compileSdk 36`):

- **Core modules (5)**: `:core:design`, `:core:common`, `:core:crypto`, `:core:sync`, `:core:interop`
- **App modules (8)**: `:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-clock`, `:app-files`, `:app-suite`

Repository: `https://github.com/team-ph4r0s/PharosSuite`  
Maintainers: `@Johnny-Wickky`, `@bezpaniki-arch`, `@ghostoftheeleven` (`@team-ph4r0s`, `@ph4r0s-team`)

## Flavor isolation and manifest boundaries

- **Core modules**: `:core:design`, `:core:common`, `:core:sync`, and `:core:interop` declare no Android permissions. `:core:crypto` declares local-only `USE_BIOMETRIC` and `USE_FINGERPRINT` (`maxSdkVersion="28"`) for `BiometricVaultHelper`.
- **Base app manifests**: all 8 `:app-*` `src/main/AndroidManifest.xml` files declare zero `INTERNET`, zero `ACCESS_NETWORK_STATE`, and zero `USE_EXACT_ALARM`. Optional `MANAGE_EXTERNAL_STORAGE` is permitted **strictly in `app-files/src/main/AndroidManifest.xml` only** (zero in the other 7 apps) and falls back cleanly to Android SAF when not granted.
- **`offline` flavor**: all 7 `offline`-capable apps (`contacts`, `dialer`, `messages`, `calendar`, `notes`, `clock`, `files`) remove transitive `INTERNET` and `ACCESS_NETWORK_STATE` (from `androidx.work:work-runtime`) via `tools:node="remove"` in `src/offline/AndroidManifest.xml`, leaving **`0` active network permissions** in merged `offline` APKs. `app-files/build.gradle` declares `jsch`, `smbj`, and `bcprov` solely under `standardImplementation`, so they are omitted completely from `offline` APKs.
- **`standard` flavor**: adds `INTERNET` and `ACCESS_NETWORK_STATE` via `src/standard/AndroidManifest.xml` strictly for user-initiated or user-enabled actions (E2EE cloud sync, remote file server connections in `PharosFiles`, opt-in GitHub Releases update checks, and verified APK downloads in `PharosSuite`).
- **`:app-suite` (`standard` only)**: isolates `INTERNET`, `ACCESS_NETWORK_STATE`, `REQUEST_INSTALL_PACKAGES`, and `POST_NOTIFICATIONS` strictly to `app-suite/src/standard/AndroidManifest.xml`, and scopes its `pharos-suite://` intent filter to `android:host="app"`.
- **Cleartext disabled across all 8 apps**: all 8 `app-*/src/main/AndroidManifest.xml` files declare `android:usesCleartextTraffic="false"` (`8/8`) and reference a system-CA-only `network_security_config.xml`.
- **`FileProvider` & `DocumentsProvider` scoping**: 6/8 apps (`:app-contacts`, `:app-dialer`, `:app-messages`, `:app-calendar`, `:app-notes`, `:app-files`) declare non-exported `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`, `android:grantUriPermissions="true"`). `:app-messages` exposes strictly `cacheDir/mms_handoff/` (`<cache-path name="mms_handoff" path="mms_handoff/" />`) solely for Arca handoff. `:app-files` additionally declares `PharosVaultDocumentsProvider` (`${applicationId}.vault.documents`, `android:permission="android.permission.MANAGE_DOCUMENTS"`) exposing opt-in unlocked directory vaults with zero plaintext disk staging. `:app-clock` and `:app-suite` declare no content providers.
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

### `PHAR03` multi-suite streaming vault (`PharosVaultStream`, `VaultCipherSuite`, `KuznyechikEngine`)

```text
MAGIC("PHAR03", 6B) | VERSION(0x03, 1B) | KDF_ID(0x01, 1B) | CIPHER_SUITE_ID(1B) | ITERATIONS(4B BE) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)
```

- **Header and suites**: 61-byte big-endian header binding all header bytes, `chunkIndex`, and `isFinal` into authentication. Supported `VaultCipherSuite` values:
  - `0x01` **`AES_256_GCM`**: streaming `AES/GCM/NoPadding` (128-bit tag), keeping format parity with `PHAR02`.
  - `0x02` **`KUZNYECHIK_256`**: pure-Kotlin **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`KuznyechikEngine`, 128-bit block / 256-bit key) in CTR mode with **Encrypt-then-MAC `HMAC-SHA256`** (`32`-byte tag), verified against **RFC 7801 Section 5** test vectors. Round keys and scratch buffers are wiped via `wipe()`.
  - `0x03` **`CASCADE_AES_KUZNYECHIK`**: inner Kuznyechik-CTR + HMAC-SHA256 wrapped inside outer `AES-256-GCM`, with independent **HKDF-SHA256** (RFC 5869) subkeys derived per layer and per role (`pharos-v3-cascade-kuz-enc`, `pharos-v3-cascade-kuz-mac`, `pharos-v3-cascade-aes-gcm`, `pharos-v3-cascade-inner-nonce`). Inner HMAC is verified before inner CTR decryption.
- **Header inspection**: `PharosVaultStream.inspectCipherSuite` reads at most 61 bytes to detect `PHAR03`, `PHAR02`, or `ATEL01` cipher suite without decrypting. Tampered headers, downgraded versions, chunk swaps, truncation, trailing bytes, or tag/MAC bitflips fail authentication and throw `DecryptionAuthException`.

### `PHRK02` raw-key multi-suite streams & `DirectoryVaultEngine` (`:core:crypto`)

```text
MAGIC("PHRK02", 6B) | VERSION(0x02, 1B) | CIPHER_SUITE_ID(1B) | CHUNK_SIZE(4B BE) | SALT(32B) | BASE_NONCE(12B)
```

- **56-byte header & HKDF-SHA256 subkeys**: derives domain-separated per-file subkeys (`pharos-raw-v2-aes-gcm`, `pharos-raw-v2-kuz-ctr-enc`/`-mac`, `pharos-raw-v2-cascade-*`) from the vault's 32-byte `contentKey` and supports `AES_256_GCM`, `KUZNYECHIK_256`, and `CASCADE_AES_KUZNYECHIK`.
- **Cryptomator-style sharded directory vaults (`DirectoryVaultEngine`)**: `vault.pharos.json` wraps a 64-byte master key (`contentKey[32] || nameKey[32]`) using `PBKDF2WithHmacSHA256` + `AES/GCM/NoPadding` with AAD binding `vaultId` and `cipherSuite.id`. Ciphertext entries live in sharded `d/<2-char hex>/<62-char hex>` directories keyed by `SHA-256(dirId)`; encrypted files (`<encName>.phf`) stream as `PHRK02`, and encrypted subdirectory pointers (`<encName>.phd`) use AES-256-GCM (`0x01 || iv(12B) || ct+tag`) with strict size bounds and `MAX_TREE_DEPTH = 128`.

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
- **`VaultFileManager`**: wraps SAF `ContentResolver` streams; caps in-memory reads at `64 MiB` (`MAX_MEMORY_VAULT_BYTES`), emits `PHAR02` on `writeEncryptedStream`, and reads `PHAR03`, `PHAR02`, and `ATEL01`. `writeEncryptedStream` requires an explicit app-private `stagingDir` (ambient `java.io.tmpdir` is never used), stages ciphertext before opening the target URI in truncate mode (`"wt"`), and deletes staging files plus wipes passphrases in `finally`.
- **Shared export cache sweep & IPC grants**: `SafFileHelper.cleanupSharedCache` sweeps `cacheDir/shared/` with a **5-minute (`5L * 60L * 1000L` / `300_000L` ms)** TTL, enforcing canonical-root containment and skipping symlinks. Share choosers attach `ClipData` alongside `Intent.FLAG_GRANT_READ_URI_PERMISSION`. Sensitive clipboard copies (`ContactActionsHelper`, `SmsActionReceiver`, `PharosMessagesNav`) set `ClipDescription.EXTRA_IS_SENSITIVE = true` on API 33+.

## Interop and suite backups (`:core:interop`)

- **Deep-link validation (`PharosDeepLink` / `PharosDeepLinkParser`)**:
  - Accepts `pharos://<app>/<path>` and `pharos-<app>://<path>` across all 7 core apps.
  - Enforces `MAX_URI_LENGTH = 512` and `MAX_PARAM_LENGTH = 256` (surrogate-safe truncation in `sanitizeBoundedParam` / `sanitizeDialablePhone`).
  - Rejects C0/C1 ISO control characters (`\u0000..\u001F`, `\u007F..\u009F`), Unicode bidi marks/overrides/isolates (`\u061C`, `\u200E..\u200F`, `\u202A..\u202E`, `\u2066..\u2069`), zero-width characters (`\u200B..\u200D`, `\uFEFF`), line/paragraph separators (`\u2028..\u2029`), URL fragments (`#`), multi-segment paths, malformed URL encoding, duplicate query keys, and invalid integer `day` parameters.
  - Strips MMI/USSD/DTMF control characters (`*`, `#`, `,`, `;`) from dialable phone deep links (`DialNumber` and `PharosInteropRouter` dial fallback) and rejects values containing only stripped characters.
  - Sanitizes and bounds `openSmsThread` and `composeSms` parameters via `sanitizeBoundedParam` prior to both primary deep-link dispatch and `smsto:` fallback (including when encoded URI length exceeds `MAX_URI_LENGTH`).
  - Rejects leading `/` or `\`, any `\` or `:`, and `..` / `.` / Windows-reserved segments for `:app-files` relative paths.
- **Window privacy shield (`PharosPrivacyShield` / `PharosPrivacyShieldController`)**:
  - Walks the full `view.parent` chain to locate `DialogWindowProvider` windows for nested Compose dialogs and sheets, falling back to the enclosing `Activity` window.
  - Tracks whether `WindowManager.LayoutParams.FLAG_SECURE` was already set prior to acquisition so `release` never clears an externally set flag.
  - Applied across all 8 apps' main activities as well as sensitive dialogs and modal sheets (live vault and `.phvault` passphrase prompts, remote credentials and SSH key editors, locked notes, call recordings and diagnostics, Arca/guest attachment dialogs, and sync/settings overlays).
- **Suite backup codec (`PharosSuiteBackupCodec`)**:
  - Binary `PHSTE1` plaintext layout (format version `1`, flags `0`, big-endian) carrying timestamp, strict UTF-8 `suiteVersion` (max `128` bytes), module count (`0..16`), and modules sorted by `appId` with `schemaVersion`, `payloadLen`, 32-byte `SHA-256` digest, and payload.
  - Enforces control-character rejection, `MAX_TOTAL_PAYLOAD_BYTES = 64 MiB`, strict UTF-8 decoding (`CodingErrorAction.REPORT`), unique non-blank `appId`s, constant-time `MessageDigest.isEqual` digest checks, zero trailing bytes, and zeroing of internal buffers on growth and completion.
  - `encryptSuiteVault` enforces `MIN_PASSPHRASE_LENGTH = 8` and wraps `PHSTE1` inside `PHAR02`. `decryptSuiteVault` accepts `PHAR02` only.
- **Signature-pinned Arca handoff (`ArcaSafeOpener`)**:
  - Targets `org.arca.viewer` (`team-ph4r0s/arca`) via explicit `ACTION_SEND` intents restricted to `content://` URIs with non-blank authority, attaching `ClipData` and `FLAG_GRANT_READ_URI_PERMISSION`. Never invokes `Intent.createChooser`.
  - Fails closed if Arca is missing, multi-signed, or signed by any certificate other than Arca's separate pinned single-signer SHA-256 fingerprint (checked in constant time via `MessageDigest.isEqual`):
    `3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`
  - `openInstallArcaInSuite` opens `pharos-suite://app/arca` in `PharosSuite` if installed, falling back to `https://github.com/team-ph4r0s/arca/releases`.
  - Sanitizes and surrogate-safely truncates MIME types (`128` chars) and display names (`256` chars) via `PharosDeepLinkParser.stripControlChars`.

## Sync engine, audit logging, OAuth, and update checks (`:core:sync`)

- **Outbound gateway (`PharosHttpClient`)**: blocks requests unless consent returns `true` (default `false`); validates hosts against `HostAllowlist` initially and on every redirect hop; disables automatic redirects (`MAX_REDIRECTS = 3`); strips `Authorization`, `Cookie`, and `Proxy-Authorization` on cross-origin redirects; enforces `HttpsURLConnection` (plaintext `http://` disallowed unless explicit local LAN flag permits `localhost`, `127.0.0.1`, or RFC 1918 IPv4); rejects CR/LF header injection; enforces `CONNECT_TIMEOUT_MS = 20,000`, `READ_TIMEOUT_MS = 60,000`, and `MAX_RESPONSE_BYTES = 64 MiB`.
- **Host allowlist & path traversal rejection**: allows only documented Google OAuth/Drive hosts, Yandex OAuth/Disk hosts (`*.disk.yandex.net` / `*.yandex.net` scoped to `YANDEX_DISK`), and user-registered WebDAV hosts. Rejects URL userinfo, encoded dot segments (`%2e` / `%2E`), unexpected query strings, and URL fragments on sync paths.
- **HLC & merge hardening**: `HybridLogicalClock` enforces a **24-hour future skew guard** against malformed or adversarial remote timestamps. Conflict forks run non-mutatingly without overwriting local state in place.
- **SAF orphan cleanup**: aborted or failed SAF writes clean up orphaned temporary documents rather than leaving stray artifacts in user storage.
- **Audit log & secret redaction (`NetworkAuditLogger`, `PersistentNetworkAudit`, `redactSensitiveUrlAndText`)**: centralized `redactSensitiveUrlAndText` strips URL userinfo (`https://user:pass@host` and bare `user:pass@host`), sensitive query/form/matrix parameters (`access_token`, `refresh_token`, `id_token`, `code`, `code_verifier`, `client_secret`, `token`, `sig`, `key`, `authorization`, `password`, `pwd`, `secret`, `session`, `csrf`, `cookie`, `state`), `Bearer`/`Basic`/`OAuth` auth scheme values, and `Cookie`/`Set-Cookie` headers. The thread-safe ring buffer (`DEFAULT_MAX_ENTRIES = 500`) persists redacted metadata only (timestamp, HTTP method, lowercase host, sanitized path, byte counts, status code, duration, provider type, blocked flag, brief error note). Headers, cookies, tokens, OAuth codes, passwords, and bodies are never logged.
- **OAuth 2.0 PKCE without Play Services (`PharosOAuthManager`, `PkceUtils`, `KeystoreOAuthTokenStore`)**:
  - HTTPS-only authorization and token endpoints; RFC 8252 Custom Tabs flow with `ACTION_VIEW` fallback; `isSafeRedirectUri` validation on configured redirect URIs; 32-byte `SecureRandom` verifier (`S256`) and 128-bit `state` verified with `MessageDigest.isEqual`.
  - No embedded `client_secret`; public Client IDs come from build-time `BuildConfig` (`PHAROS_GDRIVE_CLIENT_ID`, `PHAROS_YANDEX_CLIENT_ID`). `WebDavPreset` credentials are handled in wipeable `CharArray` buffers.
  - Callback parsing rejects duplicate query keys; token responses are capped at `64 KiB` and parsed by a bounded JSON reader (`MAX_DEPTH = 8`); raw token response byte buffers are wiped after parsing; `PendingAuthRequest.toString()` and `OAuthTokens.toString()` redact secrets.
  - `KeystoreOAuthTokenStore` encrypts tokens in `MODE_PRIVATE` `SharedPreferences` via `KeystoreKeyManager` with `providerKey` bound as AAD; invalidates cleanly when Keystore keys are rotated/invalidated and removes entries on disconnect.
  - Minimal scopes: Google Drive `drive.appdata`, Yandex Disk `cloud_api:disk.app_folder`. Proton Drive uses the local Android SAF bridge (`ProtonDriveSafBridge`) with no direct API calls.
- **Update checker (`GitHubReleaseUpdateChecker`)**: disabled completely in `offline` builds. In `standard`, performs unauthenticated HTTPS GET requests to `api.github.com` with redirects disabled, bounded response reads, static headers (zero PII/device IDs), configurable interval (default 7 days, up to 30 days, manual, or off), and logs attempts through `NetworkAuditLogger` / `PersistentNetworkAudit`.

## Per-app security controls

- **PharosFiles (`:app-files`)**:
  - Arca-only safe opening is **ON by default** for documents and attachments (including from Recents and live directory vaults) via `ArcaSafeOpener`, warning clearly when Arca is missing or carries an unofficial signing certificate.
  - Optional `MANAGE_EXTERNAL_STORAGE` is scoped **strictly to `:app-files` only** (zero in the other 7 apps) with Android SAF fallback when not granted, multi-root canonical path containment across internal storage and SD/OTG volumes, a 30-day Trash bin, and a cancellable transfer queue.
  - Live Cryptomator-style `PHRK02` directory vaults (`VaultSessionManager` with optional Keystore-backed biometric unlock and auto-lock) and `PharosVaultDocumentsProvider` (`android:permission="android.permission.MANAGE_DOCUMENTS"`): exposes only opt-in vaults (`exposeInDocumentsProvider == true`), never leaks filenames/sizes/timestamps/streams while locked, streams reads/writes through `ParcelFileDescriptor.createReliablePipe` with zero plaintext temporary files on disk, and detaches cancellation listeners on teardown.
  - `PharosPrivacyShield` covers browser dialogs, live vault screens, `.phvault` archive dialogs, remote connection editors, and SSH key manager sheets.
  - `offline` builds omit `com.github.mwiede:jsch:2.28.10`, `com.hierynomus:smbj:0.15.0`, and `org.bouncycastle:bcprov-jdk18on:1.87` completely via `standardImplementation`.
  - `ArchiveEngine`: pre-canonical symlink check and canonical directory containment (`resolveSafeDestination`) blocking Zip-Slip traversal, null bytes, backslashes, drive prefixes, and `.`/`..` segments; rejects TAR symlinks (`'2'`), hardlinks (`'1'`), and unsupported entry types; enforces `MAX_ENTRIES = 1,000` and `MAX_UNCOMPRESSED_BYTES = 64 MiB` bomb guard across ZIP, TAR, and `.phvault` operations (allowing cascade framing headroom for `PHAR03`); performs safe staging cleanup on failure/cancel. `.phvault` creation supports selecting `AES-256-GCM` (`PHAR02` compatible), **GOST R 34.12-2015 «Кузнечик» (Kuznyechik)** (`PHAR03`), and **Cascade `AES-256-GCM + Кузнечик`** (`PHAR03`) (`MIN_PASSPHRASE_LENGTH = 8`).
  - Remote transports (`standard` only): WebDAV strips UTF-8 BOM, disables XXE/external entity resolution, and strips untrusted `Destination` headers. FTPS enforces `TLSv1.3`/`TLSv1.2`, `HTTPS` hostname verification (`endpointIdentificationAlgorithm = "HTTPS"`) on control and data sockets, and sends `PBSZ 0` / `PROT P` strictly before `USER`/`PASS`; all FTP verbs/arguments reject CR, LF, NUL, and ISO control characters to prevent command injection; `PASV` data endpoints must match the control peer IP. Plaintext FTP is hard-blocked unless `allowPlaintextFtp` is explicitly acknowledged via an amber warning banner. SMB (`SmbClient`) always requires packet signing (`withSigningRequired(true)`) and enables SMB3 encryption by default (`requireSmbEncryption`), displaying an explicit amber warning when encryption is turned off (signing-only mode). SFTP supports SSH key auth with TOFU host key verification. Remote credentials live exclusively in `KeystoreKeyManager`-encrypted storage (`RemoteConnectionStore`), are never pre-filled in the edit UI, are held in `CharArray` buffers wiped after use, and are scrubbed from errors/audit records via `redactSensitiveUrlAndText`.
  - `FileChecksumEngine` computes streaming `SHA-256` and `SHA-512` digests with an `8 KiB` buffer.
- **PharosMessages (`:app-messages`)**:
  - Strictly local SMS/MMS storage; declares default SMS/MMS permissions (`SEND_SMS`, `RECEIVE_SMS`, `READ_SMS`, `RECEIVE_MMS`, `READ_CONTACTS`, `READ_PHONE_STATE`, `POST_NOTIFICATIONS`, `VIBRATE`) with `FOREGROUND_SERVICE` and `SystemForegroundService` removed. Observes incoming SMS live via `ContentObserver`, resolves local contact names, deduplicates `+7` / `8` threads locally, and surfaces an explicit `ROLE_SMS` exclusivity notice explaining Android's default-SMS requirement.
  - **Arca-only safe MMS attachment opening (ON by default, `open_attachments_only_in_arca`)**: executes preflight `ArcaSafeOpener.inspectArca` verification before staging MMS attachments into `cacheDir/mms_handoff/` (`MAX_MMS_HANDOFF_BYTES = 32 MiB`, `DEFAULT_HANDOFF_MAX_AGE_MS = 300_000L` / 5-minute auto-wipe, exposed exclusively through `FileProvider`) and hands them off via `ArcaSafeOpener` with zero untrusted decoding in the main process. Requires **Arca** to be installed (via `PharosSuite` or GitHub Releases) and displays an in-app **Arca verification banner** (`ArcaInboxBanner`) when Arca is missing or carries an unofficial signature. `PharosPrivacyShield` protects conversation screens and Arca/guest dialogs.
  - **Optional fallback (`GuestAttachmentSandboxService`, `GuestPayloadAnalyzer`, `GuestAttachmentInspector`)**: when Arca-only mode is disabled, attachments route over `Messenger` IPC into `GuestAttachmentSandboxService` (`android:isolatedProcess="true"`, `android:exported="false"`, zero network, zero persistent filesystem writes). Enforces a `16 MiB` limit; runs basic magic-byte, ZIP/APK/OOXML-macro (`256` entries max, no extraction), PDF active-trigger (`/JavaScript`, `/JS`, `/Launch`, `/OpenAction`, `/EmbeddedFile`), HTML/SVG/script, filename bidi/zero-width/control/double-extension spoofing, and MIME/extension mismatch checks; returns control-stripped UTF-8 preview only for plain text (`<= 16 KiB`); re-encodes safe rasters (`PNG`, `JPEG`, `GIF`, `WEBP`, source `<= 16,384 px`) to a fresh EXIF-stripped PNG (`<= 768 px`, `<= 512 KiB`); blocks dangerous/executable/macro payloads and rejects unsupported Office/PDF/ZIP files for Arca.
  - `SpamFilterEngine` applies local rules and quarantine with zero external lookups.
  - `OtpExtractor` extracts one-time codes strictly on-device.
  - `LinkSafetyInspector` parses and flags suspicious URLs offline with zero automatic HTTP fetches or link-preview requests.
  - Lock-screen notification previews redact sensitive message contents.
- **PharosNotes (`:app-notes`)**:
  - Arca-only safe opening is **ON by default** for non-voice file attachments via `ArcaSafeOpener` (requiring Arca to be installed, warning on unofficial signatures); voice memos remain inline. Built-in local reminders use user-controllable `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`).
  - `LockedNoteCrypto` encrypts/decrypts locked note bodies with `PHAR02` (`MIN_PASSPHRASE_LENGTH = 4`), strict UTF-8 decoding, and passphrase/plaintext zeroing in `finally`. `NotesRepository` scrubs plaintext `contentMarkdown` and `tags` when mapping any locked or encrypted entity to domain models, preventing accidental plaintext leakage into list previews, search, or exports. `PharosPrivacyShield` protects the main window, editor dialogs, settings, voice memo cards, and sticky-note widget configuration.
  - Inline voice memos (`VoiceMemoPlayerCard`, `VoiceMemoSheet`, `AmplitudeCaptureBuffer`): `48`-bar interactive waveform scrubber (tap + drag seek), `1× / 1.5× / 2×` playback speed, live recording amplitude capture, locked-note attachment guards stopping playback/access on locked notes, and an unbypassable explicit legal consent disclaimer reminding users that recording without consent/notice may violate local laws and proceeds strictly at their own risk.
  - `NoteAttachmentHelper.copyPhotoStrippingExif` restricts source schemes to `content://` or `android.resource://`, caps input at `16 MiB`, validates bounds before decode, applies EXIF orientation, flattens alpha onto white, and re-encodes fresh JPEG (stripping EXIF/GPS metadata). Stale exports in `cacheDir/shared/` are swept by `SafFileHelper.cleanupSharedCache`.
  - `NoteExportEngine.exportHtml` emits a strict CSP (`default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none';`), escapes HTML text/attributes, enforces bounded recursive inline Markdown label sanitization (`MAX_MARKDOWN_SANITIZE_DEPTH = 8`) against nested XSS/URI payloads, and restricts link schemes to `https://`, `http://`, and `mailto:`. ZIP export skips locked notes and caps at `500` notes / `16 MiB`.
- **PharosCalendar (`:app-calendar`)**:
  - Declares `READ_CALENDAR` (no `WRITE_CALENDAR`), `READ_CONTACTS`, and `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`).
  - `IcsCodec` enforces `MAX_ICS_BYTES = 4 MiB` on parse and serialize; temporary `.ics` export files are cleaned up after share/completion.
  - `CalendarWidgetUpdater` avoids exposing sensitive details in widget state when restricted and shares exports only via non-exported `FileProvider`.
- **PharosDialer (`:app-dialer`)**:
  - Call recording defaults to `AutoRecordMode.OFF`; uses a 3-tier capability model (`TIER_1_NATIVE`, `TIER_2_SHIZUKU`, `TIER_3_ROOT_VOICE_CALL`) via `PrivilegedTierDetector` without bundling a third-party Shizuku SDK.
  - Unbypassable legal consent notice (`RecordingLegalWarningCard` / `RecordingLegalWarningDialog`) gates enabling recording rules (atomic consent + mode update), starting manual recording, and running the 10-second diagnostic probe in `RecordingDiagnosticScreen`. It clearly states that recording without consent/notice may be illegal depending on local laws and proceeds strictly at the user's own risk and responsibility.
  - `EncryptedRecordingStore` seals completed recordings as local encrypted containers using a 32-byte random master key wrapped by `KeystoreKeyManager`; shared temp copies are swept after 5 minutes (`300_000L` ms).
  - `CallNotificationManager` configures incoming and ongoing call channels and notifications with `VISIBILITY_PRIVATE` and redacted `publicVersion` notifications so caller name, number, and SIM label remain hidden on the lock screen.
  - `MainActivity` reuses `PharosDeepLinkParser.isUnsafeControlOrBidiChar`, caps `sanitizePhoneFilter` at `128` characters, and strips MMI/USSD/DTMF characters on both `pharos://dialer/dial` and `tel:` intents.
- **PharosContacts (`:app-contacts`)**:
  - `VCardParser` / `VCardSerializer` cap payloads at `4 MiB`; compact QR vCards cap at `400` bytes.
  - Photo import restricts URI schemes to `content://` / `file://`, caps input at `16 MiB`, downscales to max `512 px`, applies EXIF orientation, and re-encodes JPEG (`quality = 85`) to drop original EXIF metadata.
  - `ContactActionsHelper.copyToClipboard` marks copied contact fields and vCard QR payloads with `ClipDescription.EXTRA_IS_SENSITIVE = true` on API 33+.
- **PharosClock (`:app-clock`)**:
  - Uses `SCHEDULE_EXACT_ALARM` (zero `USE_EXACT_ALARM`), `AlarmRingingService` (`foregroundServiceType="mediaPlayback"`), and no `FileProvider`.
  - `AlarmRingingActivity` applies `PharosPrivacyShield(enabled = prefs.screenProtectionEnabled)` over the lock screen to protect custom alarm labels when screen protection is enabled.
- **PharosSuite (`:app-suite`, `standard` only)**:
  - `SuiteDownloadClient`: HTTPS-only `GET` with `instanceFollowRedirects = false`, manual redirect validation (`MAX_REDIRECT_HOPS = 3`) restricted to GitHub release hosts, bounded reads (`64 KiB` checksums / `64 MiB` APK), canonicalized temp storage, and `SUITE_UPDATER` audit entries.
  - `Sha256SumsParser` & `ApkIntegrityVerifier`: strict UTF-8 checksum parsing, constant-time `MessageDigest.isEqual` verification, single-signer pinned certificate matching (`OFFICIAL_CERT_SHA256`), exact `packageName` and positive non-downgrade `versionCode` checks, and explicit `OFFLINE_HAS_INTERNET` rejection when `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE` appears in an `offline` APK.
  - `SuitePackageInstaller` & non-exported `SuiteInstallResultReceiver`: enforces canonical containment inside `cacheDir/pharos_downloads/` (rejecting symlinks), re-verifies SHA-256 while streaming into `PackageInstaller.Session` to block TOCTOU tampering, binds each install session to a 128-bit `SecureRandom` nonce verified in constant time, and deletes temp APKs on completion, cancellation, or failure. Deep links are host-scoped to `pharos-suite://app`.
  - **Arca catalog entry (`SuiteCatalog.ARCA`)**: lists `team-ph4r0s/arca` (`org.arca.viewer`, offline-only, 0 permissions), reachable via `pharos-suite://app/arca`, with `.apk.sha256` checksum verification and Arca's **separate pinned signing certificate SHA-256**:
    `3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E`

## Build and APK hardening

- **Dependency metadata stripped**: all 8 `:app-*` `build.gradle` files set `dependenciesInfo { includeInApk = false; includeInBundle = false }`.
- **Backup exclusion**: all 8 apps set `android:allowBackup="false"` (`8/8`), `android:usesCleartextTraffic="false"` (`8/8`), `android:dataExtractionRules="@xml/data_extraction_rules"`, and `android:fullBackupContent="@xml/backup_rules"`, excluding `root`, `database`, `sharedpref`, `file`, and `external` domains from both `<cloud-backup>` and `<device-transfer>`.
- **Zero Android `Log.*` calls in production code**: `0` `Log.[vdiwe](` calls across `src/main` Kotlin/Java sources in all 13 modules.
- **Automated security & hygiene audit (`scripts/audit_zero_ai_and_security.ps1`)**: enforces **13 blocking checks** across Git-tracked files and commit history: (1) zero forbidden generator/tool traces in tracked text files, (2) zero tracked sensitive files (`signing/`, `local.properties`, `.env*`, keystores/keys), (3) zero private key / cloud token / PAT secret patterns, (4) zero forbidden permissions in `src/main/AndroidManifest.xml` (`INTERNET` and `USE_EXACT_ALARM` forbidden across all apps; `MANAGE_EXTERNAL_STORAGE` permitted exclusively in `app-files/src/main/AndroidManifest.xml`), (5) zero forbidden trailers/traces in `git log --all`, (6) zero local user path leaks, (7) `android:allowBackup="false"` in all 8 apps (`8/8`), (8) `<device-transfer>` `<exclude>` rules in `data_extraction_rules.xml` in all 8 apps (`8/8`), (9) no `<root-path>` or `<files-path path=".">` in `file_paths.xml`, (10) no `MODE_WORLD_READABLE`/`MODE_WORLD_WRITEABLE`, (11) no `Log.[vdiwe]` referencing secret identifiers, (12) `android:usesCleartextTraffic="false"` in all 8 apps (`8/8`), and (13) `app-messages` `GuestAttachmentSandboxService` declares `android:isolatedProcess="true"` and `android:exported="false"`.
- **Foreground service minimization**: `FOREGROUND_SERVICE` and `androidx.work.impl.foreground.SystemForegroundService` are stripped via `tools:node="remove"` from the 5 non-FGS apps (`:app-contacts`, `:app-calendar`, `:app-notes`, `:app-files`, `:app-messages`). Only `:app-dialer` (`CallRecordingForegroundService`, `microphone`) and `:app-clock` (`AlarmRingingService`, `mediaPlayback`) retain scoped foreground services.
- **R8 & resource shrinking**: all 8 `:app-*` `release` builds enable `minifyEnabled true` and `shrinkResources true` with `proguard-android-optimize.txt` and per-app ProGuard rules.
- **Debug-only StrictMode**: `PharosStrictMode.installIfDebug(BuildConfig.DEBUG)` enables log-only (`penaltyLog()`) thread and VM checks in debug builds and returns immediately in release builds.
- **Release signing**: credentials load strictly from environment variables (`SIGNING_KEYSTORE_PATH`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). Official RSA-4096 release signing certificate SHA-256 fingerprint:
  `C7:10:1F:23:D6:23:75:F7:3F:DB:CC:E8:18:C8:D0:6B:0E:DC:7C:B7:73:CB:58:A3:B1:DC:B4:E7:3C:92:3A:ED`

## Threat boundaries and known limitations

- **Attachment parsing & sandbox boundaries**:
  - **Arca (`org.arca.viewer`)** isolates untrusted document parsing using Safe Rust parsers, an ephemeral zero-import Wasm sandbox, and Android `isolatedProcess` (Wall 0) with zero permissions and strictly offline execution.
  - **`PharosMessages` optional fallback (`GuestAttachmentSandboxService`)** is a lightweight defense-in-depth inspection step running inside `android:isolatedProcess="true"` with basic byte/marker checks and platform raster decoding (`BitmapFactory`) re-encoded to PNG without EXIF. It does not match Arca's Rust/Wasm isolation, cannot safely render complex PDF/Office/archive formats, and **neither Arca nor the optional fallback claims immunity to OS kernel bugs, Binder flaws, or a compromised device**.
- **Rooted or compromised device**: an attacker with root privileges, kernel access, or active accessibility/screen-capture abuse can inspect decrypted data in memory or on screen. Software-level vault encryption does not protect against a compromised OS.
- **OS call-audio restrictions**: Android OEMs and API levels restrict capturing the remote party's voice stream during calls. `PharosDialer` surfaces honest tier capability states rather than claiming universal recording support.
- **Compromised or weak passphrase**: `PBKDF2WithHmacSHA256` (`600,000` iterations) raises offline brute-force cost, but weak user passphrases remain guessable. Argon2id is not currently implemented.
- **Residual verification items**:
  1. Verify merged `offline` APKs in CI (`aapt2 dump permissions`) across all 7 `offline`-capable apps to confirm zero transitive network permissions.
  2. Benchmark `PHAR02` PBKDF2 unlock latency on minimum-spec (`minSdk 26`) devices and evaluate adding an optional Argon2id KDF ID in a future container version.
  3. Re-test runtime-permission flows (contacts, SMS/MMS, call log, microphone/call recording, calendar, exact alarms, package install confirmation) on physical hardware prior to release tags.
  4. Audit remaining IPC defense-in-depth items (`validateAppId` character allowlist and `OpenClockTab` tab allowlist).
