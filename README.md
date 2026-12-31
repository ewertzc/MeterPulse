# MeterPulse

[![License: Apache-2.0](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Android API 29+](https://img.shields.io/badge/Android-API%2029%2B-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Android CI](https://github.com/ewertzc/MeterPulse/actions/workflows/ci.yml/badge.svg)](https://github.com/ewertzc/MeterPulse/actions/workflows/ci.yml)

**MeterPulse** is a native, 100% offline-first Android app for tracking utility meter readings, analyzing seasonal consumption and costs, checking annual utility bills offline, scanning meter displays & utility documents on-device, printing A4 QR meter stickers, exporting printable A4 PDF reports & handover protocols, and monitoring annual prepayment balances right from your homescreen.

<table>
  <tr>
    <td align="center" width="25%">
      <img src="screenshots/overview_dark.png" alt="Overview (Graphite Dark)" width="100%" /><br />
      <sub><b>Overview (Graphite Dark)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/meter_detail_dark.png" alt="Meter Details (Graphite Dark)" width="100%" /><br />
      <sub><b>Meter Details (Graphite Dark)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/contracts_light.png" alt="Contracts (Polished Light)" width="100%" /><br />
      <sub><b>Contracts (Polished Light)</b></sub>
    </td>
    <td align="center" width="25%">
      <img src="screenshots/settings_light.png" alt="Settings Hub (Polished Light)" width="100%" /><br />
      <sub><b>Settings Hub (Polished Light)</b></sub>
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
  - **Balcony Solar (*Balkonkraftwerk*):** Solar generation (`kWh`) and euro savings (`€`) via a custom savings rate or automatic fallback to your active household electricity tariff — cleanly excluded from prepayment budget rings and household total costs to avoid double-counting.
  - **Gas:** Volume tracking (`m³`) with configurable `z`-factor and calorific value (`Hs`) thermal `kWh` conversion.
  - **District Heating / Heat:** Direct thermal energy meters (`kWh`).
  - **Water:** Cold water, hot water, and garden water (`m³`, with optional wastewater exclusion).
  - **Meter Replacements & Rollovers:** Seamless supply-point continuity across meter swaps and counter rollovers.
- **On-Device Camera OCR Scanner & Guided Meter Round (*Keller-Runde*):**
  - Live CameraX viewfinder with manual ROI framing, torch control, stability locking, proof-photo capture, and **1-tap inline digit editing** directly inside the frozen review preview.
  - Combines on-device **Google ML Kit Text Recognition** with a custom **pure-Kotlin 7-segment LCD decoder** (tuned for reflective digital Iskra & Qundis displays with automatic `kWh` edge splitting and leading-zero normalization).
  - **Guided Meter Round (*Keller-Runde*):** Step through all active meters sequentially with progress tracking, OCR shortcut, built-in **flashlight toggle** (safe lifecycle auto-off), and direct Android **App Shortcuts** (long-press the launcher icon for *Scan* or *Meter round*).
- **Printable A4 QR Meter Stickers & Instant QR Jump:**
  - Generate crisp, print-safe A4 cut-out QR sticker sheets (single meter or all active meters) with zero PII in the QR payload (`meterpulse://meter/{id}`).
  - Scan a sticker via the **in-app offline QR scanner** or a compatible system camera app to jump straight into the OCR scanner for that exact meter.
- **Visual Meter Details & Reading Timeline:**
  - Compact above-the-fold header paired with an interactive 12-month daily-average trend graph (Bezier curve with exact reading markers, tap/drag scrubbing, and 1-tap *Analytics →* jump pre-filtered to that meter).
  - **12-Month Reading Activity Strip:** At-a-glance monthly coverage tiles (`J..D`) with year filter, multi-reading indicators, tap-to-filter history, and reading cadence stats.
  - **Compact Visual Timeline:** Month-grouped entries with relative daily-usage intensity bars, >30-day gap indicators, and inline proof-photo badges.
- **Contracts, Prepayment Mix Hero, Budget Ring (*Abschlags-Ampel*), Document Scan & Tariff Simulator:**
  - **Prepayment Mix Hero & Decluttered Contract Cards:** Monthly total prepayment overview with a medium-colored mix bar and legend, clean top-bar `+ Contract` action (zero FAB overlap), billing cycle progress bar, visual current-vs-recommended prepayment scale, equal-height 3-column tariff grid (`Work` | `Base` | `Prepayment`), single `⋮` menu, and collapsible tariff period history with upcoming-period hints.
  - Multi-period tariff history (base fee, work price / HT & NT / feed-in tariff, annual bonus, water & wastewater rates).
  - **On-Device Contract & Tariff Letter Scan:** Extract rates, base fees (annual or monthly), prepayments, gas `z`/`Hs` factors, and dates locally from unlocked PDFs or photographed letters to prefill contract and tariff forms without storing documents.
  - **Interactive Prepayment Budget Ring** comparing projected net cost against scheduled prepayments with per-utility drill-down, Credit / On-Track / Deficit indicators, and **concrete monthly prepayment recommendations** (suggested new installment + Euro delta).
  - **Offline Utility Bill Checker (*"Is my annual bill right?"*):** Verify active and past utility contracts (final bills included) by comparing your measured consumption (incl. HT/NT split & gas thermal `kWh`), expected gross costs, prepayments, and balance against your invoice — with optional on-device PDF/photo invoice prefill, traffic-light verdict, rule-based cause hints, and 1-tap privacy-safe report copy.
  - **Offline Tariff Switch Simulator (*"What if?"*):** Compare any candidate tariff against your active contract using your real 12-month usage history (Year 1 incl. switching bonus vs. Year 2+ ongoing costs) plus a **1-tap privacy-safe Usage Summary copy** (optional 5-digit postal code, strictly without names, addresses, or meter/contract numbers).
  - **Provider Report Checklist:** Bundle all active meters, meter/contract numbers (1-tap copy), and latest readings for end-of-cycle provider reporting with 1-tap *Reported* tracking and direct access to handover PDFs.
- **Interactive Analytics, Sparklines & Plausibility Checks:**
  - Switch between **Consumption** and **Cost (€)** (or **Generation** and **Savings (€)** for Balcony Solar) across **Month**, **Quarter**, and **Year** granularities with year-over-year (`vs. LY`) comparisons and event markers.
  - Overview dashboard cards feature daily-average sparklines, a quick-entry bottom sheet with flashlight toggle, editable meter installation dates, and **EV-aware consumption outlier / typo detection** before saving and on dashboard cards.
- **On-Device A4 PDF Annual Reports & 1-Tap Handover Protocols:**
  - **Annual Reports with Multi-Year Comparison:** Generate and share printable, 100% local A4 PDF reports (calendar year with `2–10+` year comparisons or active vs. previous billing cycle, fair day-normalized YoY deltas, all meters or single meter) using Android's native `PdfDocument` — zero cloud services, zero credentials included.
  - **1-Tap Meter Handover Protocol (PDF):** Export printable A4 move-in, move-out, or meter replacement protocols with register-separated readings, optional EXIF-safe proof-photo thumbnails, writing lines for blank fields, and an atomic signature block.
- **Material 3 Homescreen Widget (Jetpack Glance):**
  - Adaptive `2×2`/`2×3` (compact) and `4×2`/`4×3` (wide) widgets featuring the **Prepayment Budget Ring** with a 2-row wrapped legend for 3–4 utilities, per-meter **mini sparklines**, manual refresh, and a **1-tap OCR scanner shortcut** in Polished Light and Graphite Dark.
- **Local Reminders (100% On-Device):**
  - Configurable monthly reading reminders (day `1–28` or *Last day of month*) with a toggleable **Smart Skip** (skips only when all active meters already have a reading within the last 3 days, automatically bypassed on Dec 31 & Jan 1 so year-end readings always trigger) plus a `+24 h` snooze action.
  - Optional contract/billing-cycle deadline alerts (`14`/`30`/`60`/`90` days ahead, strictly filtered to active meters & deduplicated per billing cycle) and 30-day backup reminders.
- **Compact Settings Hub-and-Spoke Experience:**
  - Calm single-screen Settings hub with a 3-tile Documents quick-action row (**Annual PDF**, **Handover PDF**, **QR Stickers**), inline **Theme** (`System` / `Light` / `Dark` — Polished Light & Graphite Dark) & Dynamic Color controls, conditional **Backup Health Banner** (shown only when attention is needed), and 4 live-summary rows opening dedicated sub-screens or sheets for **Reminders**, **Backup & Restore**, **CSV Import & Export**, and **Home Assistant Sync**.
- **Data Portability, Rotating Auto-SAF-Backup & Calm Backup Health Banner (JSON & CSV):**
  - Full versioned **JSON backup & atomic restore** covering all 8 database tables with pre-restore structural & referential integrity validation.
  - **Automatic local SAF folder backup** (*Off*, *After new reading*, or *Weekly*) with configurable file rotation (`3`/`5`/`10` copies) — strictly excluding Home Assistant tokens — plus a calm in-app backup status banner in Settings when no backup exists, the last backup is `> 30` days old, or auto-backup needs attention.
  - **Formula-safe CSV export & guided CSV import** (automatic protection against spreadsheet formula injection).
- **Optional Home Assistant Pull Sync:**
  - Map local Home Assistant sensor entities (LAN / `.local` / `.fritz.box`) to MeterPulse registers for manual or periodic background pulls via WorkManager.
- **Bilingual UI:** English (default) and German (`de`).

---

## Installation

Download the latest signed release APK (`v1.5.0`) directly from **[GitHub Releases](https://github.com/ewertzc/MeterPulse/releases)**.

Verify the downloaded APK's integrity against the published `SHA256SUMS` checksum before installing:

```bash
sha256sum -c SHA256SUMS
```

Or on Windows PowerShell:

```powershell
Get-FileHash .\MeterPulse-v1.5.0.apk -Algorithm SHA256
```

Enable installation from unknown sources on your Android device (Android 10 / API 29 or newer) and install the APK. Upgrading in place over an existing `v1.4.0`, `v1.3.0`, `v1.2.0`, `v1.1.0`, or `v1.0.0` installation preserves all local meters, readings, contracts, and settings (the Room database schema remains unchanged at `v1`).

---

## Architecture & Tech Stack

MeterPulse follows a clean three-layer architecture with strict separation between pure domain math and Android framework code:

- **`domain/` (Pure Kotlin, zero `android.*` or third-party imports):** Deterministic `BigDecimal` interpolation, rollover & replacement timelines, gas thermal conversion, tariff cost & balcony solar savings calculation, meter detail trend/activity/timeline insights, prepayment mix & billing cycle progress math, prepayment projection & budget ring geometry, prepayment recommendations, offline utility bill verification & summary formatting, EV-aware outlier detection, tariff switch simulation & usage summary formatting, guided meter round queue, QR payload validation, reminder scheduling, backup health evaluation, Settings hub live-summary builders, multi-year PDF report, handover protocol & widget layout builders, CSV/JSON serialization & validation, Home Assistant payload parsing, contract letter & utility bill parsing, and the 7-segment LCD decoder.
- **`data/`:** Room (`SQLite` + KSP, exported schema `v1`), Jetpack DataStore, Google Tink AEAD token storage, Storage Access Framework (SAF) bounded I/O & rotating auto-backup, native `PdfDocument` rendering (multi-year annual reports, handover protocols with EXIF-safe thumbnails & A4 QR stickers) and `PdfRenderer` document scanning, offline ZXing Core QR encoding/decoding, Jetpack Glance widget provider & Canvas chart renderer, local WorkManager reminders, and opt-in Home Assistant WorkManager sync.
- **`ui/`:** Jetpack Compose + Material 3 Expressive with **Polished Light**, **Graphite Dark**, and optional Material You Dynamic Color (with semantic contrast & control overrides); `@HiltViewModel` + `StateFlow` (`collectAsStateWithLifecycle()`).
- **Charts, Widget, Camera & QR:** [Vico Charts](https://github.com/patrykandpatrick/vico), Jetpack Glance, CameraX, bundled on-device ML Kit Text Recognition, and [ZXing Core](https://github.com/zxing/zxing) (Apache-2.0, offline QR).
- **Verification:** **342 unit tests** across 53 test suites covering domain math, meter detail insights & Bezier curve markers, contract prepayment mix & billing cycle math, settings hub summaries, balcony solar savings & double-counting guards, budget ring geometry, prepayment recommendations, utility bill verification & invoice parsing, contract document parsing, reminders (incl. Smart Skip 3-day window & year-end bypass), theme preference persistence, auto-backup rotation & backup health evaluation, EV-aware outlier detection, tariff simulation, meter round queues, QR payload & round-trip decoding, multi-year PDF reports, handover protocols, widget graphic budgets & legend layout, OCR parsing, 7-segment decoding, backup/CSV portability, Home Assistant security boundaries, and architecture/schema guards.

---

## Building from Source

### Prerequisites

- **JDK 21** (e.g. Eclipse Temurin 21)
- **Android SDK** (`minSdk 29`, `targetSdk 36`, `compileSdk 37`)

### Debug Build & Unit Tests

```bash
git clone https://github.com/ewertzc/MeterPulse.git
cd MeterPulse

# Run all 342 unit tests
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
