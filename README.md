# MeterPulse

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Android API 29+](https://img.shields.io/badge/Android-API%2029%2B-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Android CI](https://github.com/ewertzc/MeterPulse/actions/workflows/ci.yml/badge.svg)](https://github.com/ewertzc/MeterPulse/actions/workflows/ci.yml)

**MeterPulse** is a native, 100% offline-first Android app for tracking utility meter readings, analyzing seasonal consumption and costs, scanning meter displays on-device, and monitoring annual prepayment balances.

<table>
  <tr>
    <td align="center" width="25%">
      <img src="screenshots/overview_dark.png" alt="Overview (AMOLED Dark)" width="100%" /><br />
      <sub><b>Overview (AMOLED Dark)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/analytics_dark.png" alt="Analytics (AMOLED Dark)" width="100%" /><br />
      <sub><b>Analytics (AMOLED Dark)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/contracts_light.png" alt="Contracts (Daylight)" width="100%" /><br />
      <sub><b>Contracts (Daylight)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/settings_light.png" alt="Settings &amp; Backup (Daylight)" width="100%" /><br />
      <sub><b>Settings &amp; Backup (Daylight)</b></sub>
    </td>
  </tr>
</table>

---

## Privacy & Offline-First

- **100% Local Storage:** All meters, readings, contracts, tariff periods, and proof photos stay exclusively on your device in an offline SQLite (Room) database.
- **Zero Cloud, Zero Accounts, Zero Tracking:** No telemetry, no analytics SDKs, no remote servers, and Android cloud auto-backup is disabled (`android:allowBackup="false"`).
- **Local-Only Home Assistant Sync (Opt-In):** Network access is unused unless you explicitly enable the Home Assistant pull integration on your local LAN or VPN. Long-Lived Access Tokens are encrypted on-device with Google Tink AEAD (backed by Android Keystore) and are **strictly excluded** from JSON backups and CSV exports.

---

## Key Features

- **Multi-Utility Meter Support:**
  - **Electricity:** Single-tariff (`1.8.0`), Dual-tariff HT/NT (`1.8.1` / `1.8.2`), Bidirectional PV (`1.8.0` / `2.8.0`), and PV feed-in-only meters.
  - **Gas:** Volume tracking (`m³`) with configurable `z`-factor and calorific value (`Hs`) thermal `kWh` conversion.
  - **District Heating / Heat:** Direct thermal energy meters (`kWh`).
  - **Water:** Cold water, hot water, and garden water (`m³`, with optional wastewater exclusion).
  - **Meter Replacements & Rollovers:** Seamless supply-point continuity across meter swaps and counter rollovers.
- **On-Device Camera OCR Scanner:**
  - Live CameraX viewfinder with manual ROI framing, torch control, stability locking, and proof-photo capture.
  - Combines on-device **Google ML Kit Text Recognition** with a custom **pure-Kotlin 7-segment LCD decoder** for reflective digital displays.
- **Contracts & Prepayment Traffic Light (*Abschlags-Ampel*):**
  - Multi-period tariff history (base fee, work price / HT & NT / feed-in tariff, annual bonus, water & wastewater rates).
  - Annualized billing-cycle projection comparing projected net cost against scheduled prepayments with clear Credit / On-Track / Deficit indicators and recommended monthly adjustments.
- **Interactive Analytics & Sparklines:**
  - Switch between **Consumption** and **Cost (€)** across **Month**, **Quarter**, and **Year** granularities with year-over-year (`vs. LY`) comparisons and event markers.
  - Overview dashboard cards feature daily-average sparklines and a quick-entry bottom sheet.
- **Data Portability (JSON & CSV):**
  - Full versioned **JSON backup & atomic restore** covering all 8 database tables with pre-restore structural & referential integrity validation.
  - **Formula-safe CSV export & guided CSV import** (automatic protection against spreadsheet formula injection).
- **Optional Home Assistant Pull Sync:**
  - Map local Home Assistant sensor entities to MeterPulse registers for manual or periodic background pulls via WorkManager.
- **Bilingual UI:** English (default) and German (`de`).

---

## Installation

Download the latest signed release APK directly from **[GitHub Releases](https://github.com/ewertzc/MeterPulse/releases)**.

Verify the downloaded APK's integrity against the published `SHA256SUMS` checksum before installing:

```bash
sha256sum -c SHA256SUMS
```

Or on Windows PowerShell:

```powershell
Get-FileHash .\MeterPulse-v1.0.0.apk -Algorithm SHA256
```

Enable installation from unknown sources on your Android device (Android 10 / API 29 or newer) and install the APK.

---

## Architecture & Tech Stack

MeterPulse follows a clean three-layer architecture with strict separation between pure domain math and Android framework code:

- **`domain/` (Pure Kotlin, zero `android.*` imports):** Deterministic `BigDecimal` interpolation, rollover & replacement timelines, gas thermal conversion, tariff cost calculation, prepayment projection, CSV/JSON serialization & validation, Home Assistant payload parsing, and the 7-segment LCD decoder.
- **`data/`:** Room (`SQLite` + KSP, exported schema `v1`), Jetpack DataStore, Google Tink AEAD token storage, Storage Access Framework (SAF) bounded I/O, and opt-in Home Assistant WorkManager sync.
- **`ui/`:** Jetpack Compose + Material 3 Expressive with **Modern Daylight**, **AMOLED Dark (`#000000`)**, and optional Material You Dynamic Color; `@HiltViewModel` + `StateFlow` (`collectAsStateWithLifecycle()`).
- **Charts & Camera:** [Vico Charts](https://github.com/patrykandpatrick/vico), CameraX, and bundled on-device ML Kit Text Recognition.
- **Verification:** **143 unit tests** across 25 test suites covering domain math, OCR parsing, 7-segment decoding, backup/CSV portability, Home Assistant security boundaries, and architecture/schema guards.

---

## Building from Source

### Prerequisites

- **JDK 21** (e.g. Eclipse Temurin 21)
- **Android SDK** (`minSdk 29`, `targetSdk 36`, `compileSdk 37`)

### Debug Build & Unit Tests

```bash
git clone https://github.com/ewertzc/MeterPulse.git
cd MeterPulse

# Run all 143 unit tests
./gradlew testDebugUnitTest

# Run Android Lint
./gradlew lintDebug

# Build debug APK
./gradlew assembleDebug
```

### Signed Release Build (Optional)

Debug builds and CI require no signing configuration. To build a locally signed, R8-minified release APK, create a gitignored `keystore.properties` file in the project root:

```properties
storeFile=/path/to/your-release-keystore.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=YOUR_KEY_ALIAS
keyPassword=YOUR_KEY_PASSWORD
```

Then run:

```bash
./gradlew assembleRelease
```

The signed APK will be generated under `app/build/outputs/apk/release/`.

---

## Security

See [SECURITY.md](SECURITY.md) for details on MeterPulse's security model and how to privately report vulnerabilities.

## License

MeterPulse is licensed under the **Apache License 2.0** — see [LICENSE](LICENSE) for details.
