<div align="center">

# RECALLX

**Your Communication. Your Memories. Your Privacy.**

![Android](https://img.shields.io/badge/Android-10%2B-8B5CF6)
![Kotlin](https://img.shields.io/badge/Kotlin-Native-22D3EE)
![Privacy](https://img.shields.io/badge/Local%20Only-Encrypted-090B12)

A premium cyber-dark vault for **your own phone**: back up your call log, SMS,
selected app notifications and audio recordings — encrypted, PIN-locked, offline.

[⬇ Download APK](https://github.com/NayonCodeX/recallx/releases/download/v1.1.0/recallx-v1.1.0.apk)

</div>

## Features

- **Call Vault** — snapshot your call log (number, name, type, duration, date), search & filter
- **SMS Vault** — back up inbox/sent SMS, search & filter
- **Notification Vault** — save visible notification text for apps **you select**
  (WhatsApp, Facebook Lite, TikTok, Messenger, or any custom package), archive/delete
- **Audio Vault** — import recordings, stored encrypted, built-in player
- **PIN lock** — PBKDF2-hashed PIN, locks when the app leaves the screen, screenshot protection
- **Encrypted storage** — Android Keystore AES-256-GCM vault on-device
- **Encrypted backup** — export/import one `.rcx` file (AES-256-GCM, PIN-derived key, integrity-checked)
- **Permission wizard** — explains each permission, shows granted/denied, settings shortcuts
- **Dashboard** — real counts, storage usage, last backup time
- **Fully offline** — no INTERNET permission at all; new versions are manual APK installs
- **PIN lockout** — 5 wrong tries, then escalating wait; forgot-PIN explained in app
- **Bangla / English** toggle, optional **biometric unlock**, weekly **backup reminder**
- **Notification dedupe** — updates to one notification replace the saved copy

## Phase plan

Phase 1 (v1.1.0): PIN + lockout, encrypted vault, Notification Vault, offline,
Bangla/English, biometric option, backup reminder. Call/SMS/Audio vaults from
v1.0.0 preserved. Later phases: SMS/Call hardening, separate backup password,
Audio improvements, optional SMS restore. Threat model: [docs/THREAT-MODEL.md](docs/THREAT-MODEL.md).

## Honest limits

- Android 13+ restricted settings may block notification/SMS access for
  sideloaded APKs (App info → ⋮ → Allow restricted settings).
- Android 15+ may hide sensitive notification text such as OTPs.
- Google Play restricts SMS/call-log permissions; RECALLX is for direct APK install.

- No automatic two-way call recording — Android restricts it on most phones.
  Import recordings you already have into Audio Vault.
- No deleted-chat recovery. Notification Vault saves only text Android actually
  shows in notifications, only for apps you choose.
- SMS restore into the system SMS app is only possible for the default SMS app;
  RECALLX keeps a safe encrypted copy you can read and export.
- Everything stays on your phone. No server, no upload, no stealth collection.
- If you forget your PIN, encrypted backups cannot be opened.

## Install

1. Download the APK above.
2. Allow "install unknown apps" for your browser/file manager when Android asks.
3. Open RECALLX, create a PIN, then allow only the permissions you want.

Minimum Android 10 (API 29). Tested design target: Samsung Galaxy A10s.

## Build

```bash
gradle testDebugUnitTest lintDebug assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

GitHub Actions runs test + lint + build on every push.

## Credit

Made by **Nayon Ahamed (NayonCodeX)**
GitHub: https://github.com/NayonCodeX ·
Facebook: https://www.facebook.com/NayonAhamedOfficial

## License

MIT — see [LICENSE](LICENSE).
