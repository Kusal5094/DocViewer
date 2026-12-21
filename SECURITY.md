# Security Policy

## Privacy & Offline Architecture
- **100% On-Device Processing**: All document parsing, rendering, editing, PDF signing, merging, and format conversions run locally on your Android device with zero cloud uploads and zero analytics/tracking SDKs.
- **Hardened File Parsing**:
  - OOXML ZIP archives enforce uncompressed total size (120 MB), per-entry size (40 MB), and entry-count (5,000) limits to defend against ZIP bombs.
  - Legacy `.xls` reads are capped at 40 MB to prevent out-of-memory crashes.
  - XML parsing disables external entity expansion (`disallow-doctype-decl`, external general/parameter entities disabled).
  - External document hyperlinks are restricted to an explicit allowlist of safe schemes (`https`, `http`, `mailto`).
- **Open-Core Licensing Security**:
  - The core viewer, parsers, converters, and UI source code are open for public inspection.
  - The payment, billing, and offline activation module (`app/src/privatePro/`) is maintained privately and never published to this public repository.
  - Official release APKs are signed with a private release keystore and verify offline activation codes strictly using **asymmetric ECDSA P-256 public-key cryptography** (no private signing keys exist in the APK or repository).
  - Billing preferences are excluded from Android Auto Backup and device-to-device transfer rules.

## Reporting a Vulnerability
If you discover a security bug or crash on a crafted document, please open a GitHub issue with steps to reproduce (without sharing confidential personal documents).
