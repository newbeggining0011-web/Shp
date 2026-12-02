# Shop Manager (Offline-First Retail & Udhaar Khata Android App)

Shop Manager is an offline-first Android retail management application built natively in **Kotlin** and **Jetpack Compose** with **Room + SQLCipher (AES-256)** encrypted local storage, **Android Keystore** key protection, **WorkManager** background scheduling, offline **PDF / XLSX / CSV / Print** exports, **AES-256-GCM** encrypted backups, and optional **Google OAuth 2.0 + Google Sheets / Drive** per-customer statement synchronization.

> **Platform Note:** In this Android Kotlin/Compose environment, Shop Manager is implemented as a native Android application (Kotlin, Jetpack Compose, Material 3, Room + SQLCipher, WorkManager, CameraX + ML Kit, Retrofit/OkHttp) rather than Flutter/Dart, delivering all SRS architectural, accounting, security, backup, export, and Google Sheets synchronization requirements natively.

---

## Architecture Overview

- **Local Source of Truth (`data/local/`)**: Encrypted SQLite via `net.zetetic:sqlcipher-android` + Room (`20` normalized tables with `PRAGMA foreign_keys=ON`). All monetary values use exact integer **paise** (`Long`, `1 INR = 100 paise`) and quantities use thousandths (`Long`).
- **Domain Accounting (`domain/AccountingEngine.kt`)**:
  - Customer Balance = `Opening Balance + Total Debits - Total Credits`
  - Stock Balance = `Opening + Stock In - Stock Out + Returns - Adjustments`
  - Supplier Payable = `Opening Payable + Purchases - Payments - Returns + Adjustments`
  - Weighted-average COGS and Gross/Net Operating Profit calculations
  - FIFO 5-bucket Udhaar Ageing (`0–7`, `8–30`, `31–60`, `61–90`, `>90` days)
  - Immutable completed financial transactions (corrections/returns post compensating reversal entries)
- **Security (`core/security/`)**:
  - Random 256-bit SQLCipher database key sealed by **Android Keystore (`AES/GCM/NoPadding`)**
  - Owner & employee PINs hashed with salted **PBKDF2WithHmacSHA256** (`120,000` iterations) and progressive cooldown rate-limiting
  - Optional biometric unlock (`androidx.biometric:biometric`)
  - Hash-chained + Keystore HMAC-SHA256 tamper-evident `audit_logs` (note: tamper-evident, not tamper-proof on a rooted/compromised device)
  - Root/compromised-device heuristics (`RootDetector`) and `FLAG_SECURE` app-switcher privacy toggle
- **Offline Exports & Imports (`data/export/`)**:
  - Multi-page A4 **PDF** generation (`PdfDocument`) & Android `PrintManager`
  - Genuine OOXML **`.xlsx`** export (with formulas + cached values) and RFC-4180 **`.csv`** export
  - Safe **CSV/XLSX** product import with formula-injection neutralization
- **Encrypted Backups (`data/backup/`)**:
  - Daily automatic local encrypted backups (`BackupWorker`) + manual/SAF export to USB drive or another phone
  - Authenticated **AES-256-GCM** with **PBKDF2WithHmacSHA256** (`150,000` iterations)
  - Pre-completion decryption + `PRAGMA integrity_check` verification and automatic safety snapshot before restore
- **Optional Google Sheets Sync (`data/integration/`)**:
  - Uses Android Play Services `Identity.getAuthorizationClient` (OAuth 2.0) — **no embedded service-account private keys or client secrets**
  - Creates one private spreadsheet per enabled customer (`<Customer Name> - Customer Ledger`) and grants strictly `"reader"` (Viewer) Drive permission
  - Outbox-driven `SyncWorker` (`NetworkType.CONNECTED`, exponential backoff + jitter) rebuilds customer sheets deterministically from local SQLite and flags remote drift

---

## Google Cloud OAuth 2.0 Setup Guide (Optional Customer Sharing)

All daily shop operations work 100% offline without Google Cloud setup. To enable online Google Sheets publishing:

1. Create a project in [Google Cloud Console](https://console.cloud.google.com/).
2. Enable **Google Sheets API** and **Google Drive API**.
3. Configure the **OAuth consent screen** (add scopes `spreadsheets`, `drive.file`, `userinfo.email`).
4. Create an **Android OAuth 2.0 Client ID**:
   - **Package name**: `com.aistudio.shopmanager.kxmpzq`
   - **SHA-1 certificate fingerprint**: Obtain from your signing keystore (`keytool -list -v -keystore <keystore>`).
5. In the app, open **Customer Sharing -> Connect Google**, sign in, and grant consent.

---

## Build & Test Instructions

- **Compile Debug APK**: `gradle :app:assembleDebug`
- **Run Unit & Robolectric Tests**: `gradle :app:testDebugUnitTest`

---

## Known Limitations

1. **Google OAuth Client Registration**: Requires registering your APK's package name and SHA-1 fingerprint in Google Cloud Console before Google Drive/Sheets OAuth consent succeeds on physical devices.
2. **Viewer Access vs Screenshots**: Google Drive `"reader"` permission prevents customers from editing their sheet, but cannot prevent screenshots or copying of displayed figures.
3. **Compromised Devices**: Hash-chained HMAC audit logs detect unauthorized local edits, but cannot make a rooted device with compromised hardware keys completely tamper-proof.
