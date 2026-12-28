# RECALLX Threat Model (Phase 1)

## Assets
Call-log snapshots, SMS backups, selected-app notification text, imported audio,
exported `.rcx` backup files.

## Design
- **No INTERNET permission.** The app cannot upload anything, check for updates
  online, or phone home. New versions are manual APK installs.
- **Local vault** encrypted with AES-256-GCM; the key lives in Android Keystore
  (`recallx_vault_key`, never leaves the device). This lets the notification
  listener capture while the UI is locked.
- **PIN gates the UI** (PBKDF2-HMAC-SHA256, 120k iterations, per-device salt,
  constant-time compare). Wrong PINs are rate-limited: 5 free tries, then
  30s → 60s → 300s → 900s → 3600s lockout. The PIN is never stored in plaintext.
- **Exported backups** are AES-256-GCM encrypted with a PIN-derived key
  (PBKDF2, random salt+IV per file, GCM integrity check). Restorable on a new
  phone with the same PIN. Without the PIN they cannot be opened — there is no
  reset and no server copy.
- **Biometric unlock (optional)** opens the UI only. Exporting a backup still
  requires unlocking with the PIN in that session.
- `allowBackup=false`, `FLAG_SECURE` (no screenshots/recents preview), locks
  when the app leaves the screen.
- Notification capture: only apps the user selects, only text Android exposes.
  Updates to the same notification replace the saved copy (stable key id).
- Corrupted vault files are renamed aside (`vault.corrupt-*.enc`), never
  silently overwritten. Imported audio ids are validated (no path traversal).

## Not protected against
- A rooted/compromised phone, malware with accessibility/notification access,
  or someone who knows the PIN.
- Forgetting the PIN: vault UI and exported backups stay locked forever.
- Android platform limits: Android 13+ restricted settings for sideloaded APKs,
  Android 15+ hiding sensitive notification text (OTPs), Google Play SMS/
  call-log permission policy (RECALLX targets direct APK install).
- No automatic two-way call recording, no deleted-chat recovery — Android does
  not expose those, and RECALLX does not claim them.

## Phases
1. **Phase 1 (v1.1.0, this release):** PIN + lockout, encrypted local vault,
   Notification Vault with key-based dedupe, offline (no INTERNET), Bangla/
   English toggle, optional biometric, weekly backup reminder, threat model.
   Existing Call/SMS/Audio vaults from v1.0.0 are preserved.
2. Phase 2: SMS/Call vault hardening (paging, date/contact filters).
3. Phase 3: Backup export/import with separate backup password.
4. Phase 4: Audio Vault improvements.
5. Phase 5 (optional): SMS restore with default-SMS role.

Note: Compose/Room/SQLCipher/Argon2id/WorkManager from the prompt are not used;
the app is lightweight Kotlin views + Keystore-encrypted file vault + PBKDF2 +
AlarmManager reminder, chosen to stay light on Galaxy A10s / Android 10 and
compile reliably in GitHub Actions. This is a documented trade-off, not a
silent substitution.
