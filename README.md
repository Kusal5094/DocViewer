<p align="center">
  <img src="assets/app_icon.png" alt="DocViewer App Icon" width="112" />
</p>

<h1 align="center">DocViewer</h1>

<p align="center">
  A lightweight (~2.1 MB), 100% offline Android document viewer, smart scanner, editor, and converter built with <strong>Kotlin</strong> and <strong>Jetpack Compose</strong> for <strong>PDF</strong>, <strong>DOCX</strong>, <strong>XLSX</strong>, <strong>XLS</strong>, and <strong>PPTX</strong> files.
</p>

---

## Download & Install (Android 7.0+)

Anyone can download and install the ready-to-use APK directly on an Android device:

- **Direct APK Download**: [**Download DocViewer v1.4.2 (`DocViewer-v1.4.2.apk`, ~2.1 MB)**](releases/DocViewer-v1.4.2.apk?raw=true)
- **Website & Privacy Policy**: [DocViewer Homepage](https://kusal5094.github.io/DocViewer/) • [Privacy Policy](https://kusal5094.github.io/DocViewer/privacy-policy.html) • [Security Policy](SECURITY.md)
- **Releases Page**: Check the [GitHub Releases](../../releases) tab for tagged builds.

### Installation Steps
1. Tap the download link above on your Android phone to download `DocViewer-v1.4.2.apk`.
2. Open the downloaded file from your Notifications or Files app.
3. If prompted, allow **Install unknown apps** for your browser or file manager, then tap **Install**.

---

## Features

### Free Core Document Viewer
| Format | Capabilities |
| :--- | :--- |
| **PDF** (`.pdf`) | Native Android `PdfRenderer`, LRU page caching, **two-finger focal pinch-to-zoom** & double-tap zoom (`75%`–`350%`), **Dark/High-Contrast night invert**, reading progress bar, fast **Top/Bottom** jump buttons, and **Go to Page** dialog. |
| **Word** (`.docx`) | Lazy per-block rendering for large documents, headings, formatted runs, bullet lists, aligned tables, async downsampled embedded images, **1-tap clickable links**, **two-finger focal pinch-to-zoom**, automatic mobile typography & Unicode/Sinhala line spacing, **Read Aloud (TTS)**, fast **Top/Bottom** buttons, and keyword search with Next/Previous match jump. |
| **Excel** (`.xlsx` & `.xls`) | Multi-sheet tabs, Excel serial date formatting (`xl/styles.xml`), legacy Excel 97–2003 BIFF8/BIFF5 `.xls` support (plus SpreadsheetML XML and HTML-table `.xls` exports), **two-finger focal pinch-to-zoom**, **Lock/Freeze Row & Column panes** (Row 1, Col A, or any tapped row/column), auto-sized columns, **1-tap clickable links**, search filtering, fast **Top/Bottom** buttons, and tap-to-inspect cell bar with **Copy** and **Read Aloud**. |
| **PowerPoint** (`.pptx`) | Fit-to-screen swipeable slide deck (`HorizontalPager`) preserving presentation order, slide titles, formatted bullets, aligned tables, native `<c:chart>` extraction, zoom-scaling embedded chart images, speaker notes, **1-tap clickable links**, **two-finger focal pinch-to-zoom**, fast **Top/Bottom** buttons, **Read Aloud** per slide, slide picker dialog, and cross-slide search jump. |

### DocViewer Pro (Paid Features — 100% Offline Scan, Edit, Sign & Convert)
- **Smart Document & 2-Side ID Card / Driving License Scanner**:
  - Automatically detects document/card edges and performs hardware-accelerated **perspective crop** with draggable corner handles and **Original / Magic Color / B&W Scan** filters.
  - Dedicated **2-Side ID Card / Driving License** mode captures **Front + Back** and composes them cleanly onto one print-ready A4 copy (ISO ID-1 ratio).
  - **Save as PDF / PNG**, **1-Tap Share**, or **Attach directly** to your currently open **PDF, Word (`.docx`), PowerPoint (`.pptx`), or Excel (`.xlsx`/`.xls`)** document!
- **Create New Documents**: Create brand-new **Word (`.docx`)**, **Excel (`.xlsx`)**, or **PowerPoint (`.pptx`)** files right from the Home screen.
- **Live Inline Editing + Undo/Redo**: Edit Word paragraphs, headings, bullets, and **table cells**, Excel cells & rows, and PowerPoint titles, bullets, speaker notes, and **slide tables**—with **Undo/Redo** and unsaved-changes protection.
- **PDF Sign, Merge & Images-to-PDF**:
  - **Sign PDF Page**: Draw your signature (Black/Blue/Red ink), pick page & placement, and save or share the signed PDF.
  - **Images → PDF**: Pick multiple photos (NIC, certificates, bills) and combine them into a clean A4 PDF.
  - **Merge PDFs**: Combine multiple PDF documents into a single PDF completely offline.
  - **Split PDF & Page-to-PNG**: Extract page ranges or export pages as high-res PNGs.
- **1-Tap Share to WhatsApp / Email**: Every convert, merge, and sign tool supports both **Save to Files** and **1-Tap Share**.
- **100% Offline Format Conversion**: Word/Excel/PowerPoint → **PDF**, **XLS ↔ XLSX ↔ CSV**, and **TXT**—zero cloud uploads.
- **English / සිංහල / தமிழ் Language Switch**: Switch UI languages in 1 tap right from the Home screen.
- **One-Time Permanent Unlock (LKR 500 — No Subscriptions)**:
  - **Direct APK (Sri Lanka Bank Transfer)**: Tap the gold **Crown (Premium)** button on the Home screen to view bank details, send your **Device ID** (`DV-XXXX-XXXX`) on WhatsApp, and unlock permanently offline with a cryptographically signed **ECDSA P-256** activation code (survives clearing data and reinstalling on the same phone).
  - **Google Play Billing v7 Ready**: Automatically switches to native Google Play Billing (`docviewer_pro_lifetime`) on Google Play Store builds (`-PplayStore=true`).

### Accessibility & Reading Comfort
- **Two-Finger Focal Pinch-to-Zoom Everywhere**: Smoothly zoom whole PDFs, spreadsheets, Word docs, and slides anchored right under your fingers, or use the zoom slider and large-print presets (`100%`, `130%`, `170%`, `220%`). Your preferred text scale is remembered automatically.
- **Eye-Comfort Reading Themes**: Switch between **Light**, **Sepia (Warm Paper)**, **Dark**, and **High Contrast** (pure black with crisp white & yellow accents), including inverted night mode for PDFs and readable editor contrast on all themes.
- **Fast Top & Bottom Navigation**: One-tap floating **↑ Top** and **↓ Bottom** jump buttons across all viewers.
- **Read Aloud (Text-to-Speech)**: Listen to Word documents, presentation slides, or tapped spreadsheet cells using Android's built-in offline TTS engine.
- **Relaxed Line Spacing, Keep Screen Awake & Fullscreen Mode**: Extra line spacing for easier reading, screen-awake lock while reading, and distraction-free fullscreen mode.

### Additional Highlights
- **Starred Documents & In-Document Bookmarks**: Pin important files to the top of the Home screen, and save bookmarks to specific pages, slides, sections, or spreadsheet rows for 1-tap jumping.
- **Smart Resume Reading**: Remembers your last page, slide, section, or Excel row per document and asks *"Continue where you left off?"* when you reopen the file.
- **100% Offline & Tiny Footprint**: Pure Kotlin OOXML parsers/writers + Android `PdfRenderer`/`PdfDocument` + lightweight `jxl` for legacy `.xls` + offline scanner—minified release APK is **~2.1 MB** with zero cloud uploads.
- **Google Play Store Ready**: Configured with `applicationId = "com.kusal.docviewer"`, Play Billing Library v7, [Privacy Policy](docs/privacy-policy.html), and signed `.aab` build instructions in [PLAY_STORE_RELEASE.md](PLAY_STORE_RELEASE.md).
- **System File Integration**: Registers `ACTION_VIEW` and `ACTION_SEND` intent filters so you can open or share documents directly from file managers, email, and messaging apps.
- **Recent Files & Quick Filtering**: Persisted recent files list with type filter chips and filename search (clearing recents preserves your Starred documents).

---

## Project Structure

```text
DocViewer/
├── .github/workflows/
│   ├── android-ci.yml                 # CI: unit tests, debug APK & Play Store flag check
│   └── release.yml                    # Verifies tests & publishes pre-signed APK on v* tags
├── assets/
│   └── app_icon.png                   # App icon artwork (512×512)
├── docs/
│   ├── index.html                     # DocViewer landing page (GitHub Pages)
│   └── privacy-policy.html            # Play Store Privacy Policy (GitHub Pages)
├── releases/
│   └── DocViewer-v1.4.2.apk           # Ready-to-install signed Android APK
├── PLAY_STORE_RELEASE.md              # Step-by-step Play Store signing & launch guide
├── SECURITY.md                        # Security & open-core architecture policy
├── app/
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/                   # Adaptive, monochrome & legacy launcher icons + Light/Dark themes
│       │   └── kotlin/com/example/docviewer/
│       │       ├── MainActivity.kt
│       │       ├── billing/           # ProAccessContract (open-core interface)
│       │       ├── converter/         # DocumentWriters & PdfExportConverter (offline)
│       │       ├── data/              # RecentFilesRepository, DocumentProgressRepository, ReadingPreferences
│       │       ├── model/             # DocumentType, DocumentItem, DocumentContent
│       │       ├── parser/            # DocumentLoader, Docx/Xlsx/Xls/Pptx parsers, OoxmlUtils
│       │       ├── scanner/           # DocumentEdgeScanner (Sobel auto-edge detection & perspective crop)
│       │       └── ui/
│       │           ├── HomeScreen.kt
│       │           ├── ViewerScreen.kt
│       │           ├── ProToolsUi.kt          # Convert/Export tools sheet
│       │           ├── AppStrings.kt          # English / Sinhala / Tamil UI strings
│       │           ├── DocViewerViewModel.kt
│       │           ├── AppIcons.kt
│       │           ├── scanner/               # DocumentScannerSheet (1-side Doc & 2-side ID Card UI)
│       │           ├── theme/
│       │           └── viewers/               # Pdf/Docx/Xlsx/Pptx viewers, PdfSignatureUi, PinchZoomModifier
│       ├── publicStub/                # Open-source free-tier stub (private billing module excluded from Git)
│       ├── test/                      # JVM unit tests for parsers, writers, scanner & safety checks
│       └── androidTest/               # On-device instrumented tests across all 5 formats
├── gradle/libs.versions.toml
├── build.gradle.kts
└── settings.gradle.kts
```

## Requirements

- **JDK 17**
- **Android SDK 35** (`compileSdk = 35`, `targetSdk = 35`, `minSdk = 24`)
- **Android Studio** (or Gradle CLI)

## Building & Testing

### Windows (PowerShell)
```powershell
# Run JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build minified release APK (~2.1 MB)
.\gradlew.bat assembleRelease

# Build Google Play Store Android App Bundle (.aab)
.\gradlew.bat bundleRelease -PplayStore=true

# Run on-device instrumented tests (requires a connected device or emulator)
.\gradlew.bat connectedDebugAndroidTest

# Install release APK on a connected device
adb install -r app\build\outputs\apk\release\app-release.apk
```

### macOS / Linux
```bash
./gradlew testDebugUnitTest
./gradlew assembleRelease
./gradlew bundleRelease -PplayStore=true
./gradlew connectedDebugAndroidTest
adb install -r app/build/outputs/apk/release/app-release.apk
```

## Publishing a New GitHub Release

After building and committing your signed APK at `releases/DocViewer-vX.Y.Z.apk`, push the matching tag to run tests and publish the official GitHub Release:

```bash
git tag v1.4.2
git push origin v1.4.2
```

## License

This project is licensed under the MIT License—see [LICENSE](LICENSE) for details.
