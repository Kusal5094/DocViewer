# Security Policy

## Privacy & Offline Architecture
- **100% Free, Open-Source & On-Device**: All document parsing, rendering, smart scanning, editing, PDF signing, merging, and format conversions run locally on your Android device with zero cloud uploads, zero ads, zero payment SDKs, and zero analytics/tracking SDKs.
- **No Hardware Identifiers**: DocViewer never reads `ANDROID_ID` or other device identifiers.
- **Hardened File Parsing**:
  - OOXML ZIP archives enforce uncompressed total size (120 MB), per-entry size (40 MB), and entry-count (5,000) limits to defend against ZIP bombs.
  - Legacy `.xls` reads are capped at 40 MB to prevent out-of-memory crashes.
  - XML parsing disables external entity expansion (`disallow-doctype-decl`, external general/parameter entities disabled).
  - External document hyperlinks are restricted to an explicit allowlist of safe schemes (`https`, `http`, `mailto`).
- **Release Signing & Local Config**:
  - Official release APKs are signed with a private release keystore (`keystore.properties`, excluded from Git).
  - Optional local donation details (`donation.properties`) are gitignored so personal bank/contact details never leak into the public repository.

## Reporting a Vulnerability
If you discover a security bug or crash on a crafted document, please open a GitHub issue with steps to reproduce (without sharing confidential personal documents).
