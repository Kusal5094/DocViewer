<p align="center">
  <img src="assets/app_icon.png" alt="DocViewer App Icon" width="112" />
</p>

<h1 align="center">DocViewer</h1>

<p align="center">
  A fast, <strong>100% free, open-source &amp; offline</strong> Android document viewer, smart scanner (with bundled offline English OCR), editor, and converter built with <strong>Kotlin</strong> and <strong>Jetpack Compose</strong> for <strong>PDF</strong>, <strong>DOCX</strong>, <strong>XLSX</strong>, <strong>XLS</strong>, and <strong>PPTX</strong> files.
</p>

---

## Download & Install (Android 7.0+)

Every feature in DocViewer is **completely free** — no ads, no paywalls, no subscriptions, and no tracking:

- **Direct APK Download**: [**Download DocViewer v2.4.1 (`DocViewer-v2.4.1.apk`, ~21 MB)**](releases/DocViewer-v2.4.1.apk?raw=true) *(includes bundled offline English OCR for `arm64-v8a` &amp; `armeabi-v7a`)*
- **Website & Privacy Policy**: [DocViewer Homepage](https://kusal5094.github.io/DocViewer/) • [Privacy Policy](https://kusal5094.github.io/DocViewer/privacy-policy.html) • [Security Policy](SECURITY.md)
- **Releases Page**: Check the [GitHub Releases](../../releases) tab for tagged builds.

### Installation Steps
1. Tap the download link above on your Android phone to download `DocViewer-v2.4.1.apk`.
2. Open the downloaded file from your Notifications or Files app.
3. If prompted, allow **Install unknown apps** for your browser or file manager, then tap **Install**.

---

## Support Development & Google Play Fund ($25 Goal)

DocViewer is 100% free and open source. If it saves you time for school, work, or daily document tasks, you can optionally support future development and help fund the **$25 one-time Google Play Developer registration fee** so anyone can install DocViewer straight from Google Play:

- **Inside the App**: Tap the **Support (heart)** button on the Home screen to view voluntary donation options.
- **Star & Share**: Star this repository on GitHub and share DocViewer with friends or classmates — every bit helps!

---

## Features (All 100% Free & Offline)

### Document Viewing
| Format | Capabilities |
| :--- | :--- |
| **PDF** (`.pdf`) | Native Android `PdfRenderer`, LRU page caching, **two-finger focal pinch-to-zoom** & double-tap zoom (`75%`–`350%`), **Dark/High-Contrast night invert**, reading progress bar, fast **Top/Bottom** jump buttons, and **Go to Page** dialog. |
| **Word** (`.docx`) | Lazy per-block rendering for large documents, headings, formatted runs, bullet lists, aligned tables, async downsampled embedded images, **1-tap clickable links**, **two-finger focal pinch-to-zoom**, automatic mobile typography & Unicode/Sinhala line spacing, **Read Aloud (TTS)**, fast **Top/Bottom** buttons, and keyword search with Next/Previous match jump. |
| **Excel** (`.xlsx` & `.xls`) | Multi-sheet tabs, Excel serial date formatting (`xl/styles.xml`), legacy Excel 97–2003 BIFF8/BIFF5 `.xls` support (plus SpreadsheetML XML and HTML-table `.xls` exports), **two-finger focal pinch-to-zoom**, **Lock/Freeze Row & Column panes** (Row 1, Col A, or any tapped row/column), auto-sized columns, **1-tap clickable links**, search filtering, fast **Top/Bottom** buttons, and tap-to-inspect cell bar with **Copy** and **Read Aloud**. |
| **PowerPoint** (`.pptx`) | Fit-to-screen swipeable slide deck (`HorizontalPager`) preserving presentation order, slide titles, formatted bullets, aligned tables, native `<c:chart>` extraction, zoom-scaling embedded chart images, speaker notes, **1-tap clickable links**, **two-finger focal pinch-to-zoom**, fast **Top/Bottom** buttons, **Read Aloud** per slide, slide picker dialog, and cross-slide search jump. |

### Smart Scanner, Editor, Signing & Conversion
- **Smart Document & 2-Side ID Card / Driving License Scanner**:
  - Automatic edge detection with outer-perimeter bias, **8 drag handles** (4 corners + 4 edge-midpoint bars) with a **2.8× magnifying loupe bubble**, **Rotate 90°**, live **Original / Magic Color / B&W Scan** preview (adaptive shadow-removal & integral-image B&W), and **non-destructive filter switching** on **Scan Ready**.
  - **Batch Multi-Photo Import** from Gallery (up to 12 photos), **Page Reordering** (`← Move` / `Move →`), **Offline English OCR (`Extract Text`)** with **Read Aloud (TTS)** / Copy / Share / Save `.TXT`, and **1-Tap Print (`PrintManager`)**.
  - Dedicated **2-Side ID Card / Driving License** mode captures **Front + Back** and composes them cleanly onto one print-ready A4 copy (ISO ID-1 ratio).
  - **Save as PDF / PNG**, **1-Tap Share**, or **Attach directly** to your currently open **PDF, Word (`.docx`), PowerPoint (`.pptx`), or Excel (`.xlsx`/`.xls`)** document.
- **Create New Documents**: Create brand-new **Word (`.docx`)**, **Excel (`.xlsx`)**, or **PowerPoint (`.pptx`)** files right from the Home screen.
- **Live Inline Editing + Undo/Redo**: Edit Word paragraphs, headings, bullets, and **table cells**, Excel cells & rows, and PowerPoint titles, bullets, speaker notes, and **slide tables** — with **Undo/Redo** and unsaved-changes protection.
- **PDF Page Organizer, Stamp, Sign, Merge & Images-to-PDF**:
  - **Organize PDF Pages**: Rotate (90°/180°/270°), reorder (`↑`/`↓`), or delete pages with live thumbnails inside any PDF.
  - **Add Text / Date / Stamp**: Stamp custom text, today's date, `✓ Approved`, `✓ Verified`, `PAID`, `COPY`, or `CONFIDENTIAL` with color, size, position, and border box options.
  - **Sign PDF Page**: Draw your signature (Black/Blue/Red ink), pick page & placement, and save or share the signed PDF.
  - **Images → PDF**: Pick multiple photos (NIC, certificates, bills) and combine them into a clean A4 PDF.
  - **Merge PDFs**: Combine multiple PDF documents into a single PDF completely offline.
  - **Split PDF & Page-to-PNG**: Extract page ranges or export pages as high-res PNGs.
- **1-Tap Share to WhatsApp / Email**: Every convert, merge, and sign tool supports both **Save to Files** and **1-Tap Share**.
- **100% Offline Format Conversion**: Word/Excel/PowerPoint → **PDF**, **XLS ↔ XLSX ↔ CSV**, and **TXT** — zero cloud uploads.
- **Full English / සිංහල / தமிழ் Localization & Document Tags**: 1-tap switching translates Home, Support, Smart Scanner, Edit/Convert Tools, and PDF Organizer/Stamp dialogs; organize recent files with `#Work`, `#Study`, `#IDs`, `#Bills`, or `#Personal` tags.

### Accessibility & Reading Comfort
- **Two-Finger Focal Pinch-to-Zoom Everywhere**: Smoothly zoom whole PDFs, spreadsheets, Word docs, and slides anchored right under your fingers, or use the zoom slider and large-print presets (`100%`, `130%`, `170%`, `220%`).
- **Eye-Comfort Reading Themes**: Switch between **Light**, **Sepia (Warm Paper)**, **Dark**, and **High Contrast** (pure black with crisp white & yellow accents), including inverted night mode for PDFs.
- **Fast Top & Bottom Navigation**: One-tap floating **↑ Top** and **↓ Bottom** jump buttons across all viewers.
- **Read Aloud (Text-to-Speech)**: Listen to Word documents, presentation slides, or tapped spreadsheet cells using Android's built-in offline TTS engine.
- **Starred Documents, Bookmarks & Smart Resume Reading**: Pin favorites, bookmark specific pages/slides/rows, and resume where you left off.

---

## Project Structure

```text
DocViewer/
├── .github/workflows/
│   ├── android-ci.yml                 # CI: unit tests & debug APK build
│   └── release.yml                    # Verifies tests & publishes pre-signed APK on v* tags
├── assets/
│   └── app_icon.png                   # App icon artwork (512×512)
├── docs/
│   ├── index.html                     # DocViewer landing page (GitHub Pages)
│   └── privacy-policy.html            # Privacy Policy (GitHub Pages)
├── releases/
│   └── DocViewer-v2.4.1.apk           # Ready-to-install signed Android APK (bundled offline OCR)
├── donation.properties.example        # Optional local donation config template
├── PLAY_STORE_RELEASE.md              # Signed .aab & Play Console launch guide
├── SECURITY.md                        # Security & privacy policy
├── app/
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/
│       │   └── kotlin/com/example/docviewer/
│       │       ├── MainActivity.kt
│       │       ├── converter/         # DocumentWriters & PdfExportConverter (offline)
│       │       ├── data/              # RecentFilesRepository, DocumentProgressRepository, ReadingPreferences
│       │       ├── model/             # DocumentType, DocumentItem, DocumentContent
│       │       ├── parser/            # DocumentLoader, Docx/Xlsx/Xls/Pptx parsers, OoxmlUtils
│       │       ├── scanner/           # DocumentEdgeScanner (Sobel auto-edge detection & perspective crop)
│       │       └── ui/
│       │           ├── HomeScreen.kt
│       │           ├── ViewerScreen.kt
│       │           ├── DonationSheet.kt       # Optional support & Google Play fund sheet
│       │           ├── ProToolsUi.kt          # Edit/Scan/Convert tools sheet (100% free)
│       │           ├── AppStrings.kt          # English / Sinhala / Tamil UI strings
│       │           ├── DocViewerViewModel.kt
│       │           ├── AppIcons.kt
│       │           ├── scanner/               # DocumentScannerSheet (loupe & 2-side ID Card UI)
│       │           ├── theme/
│       │           └── viewers/               # Pdf/Docx/Xlsx/Pptx viewers, PdfSignatureUi, PinchZoomModifier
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

You can build DocViewer right out of the box with **zero** extra setup. Optionally copy `donation.properties.example` to `donation.properties` (gitignored) to include your own donation details in a signed build.

### Windows (PowerShell)
```powershell
# Run JVM unit tests
.\gradlew.bat testDebugUnitTest

# Build debug APK
.\gradlew.bat assembleDebug

# Build minified signed release APK (requires keystore.properties)
.\gradlew.bat assembleRelease

# Build Google Play Store Android App Bundle (.aab)
.\gradlew.bat bundleRelease

# Install release APK on a connected device
adb install -r app\build\outputs\apk\release\app-release.apk
```

### macOS / Linux
```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew bundleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

## Publishing a New GitHub Release

After building and committing your signed APK at `releases/DocViewer-vX.Y.Z.apk`, push the matching tag to run tests and publish the official GitHub Release:

```bash
git tag v2.4.1
git push origin v2.4.1
```

## License

This project is licensed under the MIT License — see [LICENSE](LICENSE) for details.
