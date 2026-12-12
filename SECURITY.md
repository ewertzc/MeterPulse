# Security Policy

## Security & Privacy Architecture

MeterPulse is built as a **100% offline-first** Android application with a minimal attack surface:

- **No Cloud or Telemetry:** The app collects zero analytics, requires no account, and performs no background network requests by default. Android cloud auto-backup is disabled (`android:allowBackup="false"`).
- **Encrypted Local Credentials:** The optional Home Assistant integration stores Long-Lived Access Tokens exclusively on-device using Google Tink AEAD backed by Android Keystore. Tokens are never logged, never included in error messages, and strictly excluded from JSON backups and CSV exports.
- **Restrictive Network Policy:** Global cleartext HTTP is disabled in `network_security_config.xml`. Cleartext HTTP is permitted only for explicit local LAN / mDNS hostnames (`*.local`, `homeassistant.local`, `fritz.box`, `*.lan`, `*.home.arpa`, `localhost`, `127.0.0.1`), while HTTPS is supported and recommended everywhere. URL validation rejects non-HTTP(S) schemes, embedded credentials, and non-local hosts for cleartext connections.
- **Untrusted Input Hardening:**
  - CSV exports apply formula-injection sanitization (prefixing cells starting with `=`, `+`, `-`, `@`, `\t`, or `\r`) to protect spreadsheet applications.
  - CSV imports and JSON backups enforce strict size, record-count, schema-version, referential-integrity, and single-segment photo filename checks before writing to Room.
- **On-Device OCR Only:** Camera meter scanning uses CameraX, Google ML Kit Text Recognition (bundled on-device model), and a pure Kotlin 7-segment LCD decoder—no images leave the device.

## Supported Versions

Security fixes are provided for the latest released version of MeterPulse on the `main` branch.

| Version | Supported |
| ------- | --------- |
| 1.0.x   | Yes       |

## Reporting a Vulnerability

Please **do not** report security vulnerabilities through public GitHub issues.

Instead, report vulnerabilities privately via **GitHub Security Advisories**:

- https://github.com/ewertzc/MeterPulse/security/advisories

When reporting an issue, please include:

1. A clear description of the vulnerability and its potential impact.
2. Steps to reproduce or a minimal proof of concept.
3. The affected MeterPulse version and Android API level.

You can expect an initial acknowledgement within a few days and coordinated disclosure once a fix is verified and released.
