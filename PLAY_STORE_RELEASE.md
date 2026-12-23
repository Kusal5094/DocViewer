# Publishing DocViewer to Google Play Store

This guide covers everything required to sign, bundle, and publish **DocViewer** (`com.kusal.docviewer`) on the Google Play Console as a **100% free** app.

## 1. Generate Your Private Upload Keystore (One-Time Setup)

Run this command once on your machine and store the `.jks` file and passwords safely (never commit them to Git):

```powershell
keytool -genkey -v -keystore C:\Users\User\docviewer-release.jks `
  -alias docviewer `
  -keyalg RSA -keysize 2048 -validity 10000
```

## 2. Create `keystore.properties` (Gitignored)

Create `C:\Users\User\DocViewer\keystore.properties` with:

```properties
storeFile=C:/Users/User/docviewer-release.jks
storePassword=YOUR_KEYSTORE_PASSWORD
keyAlias=docviewer
keyPassword=YOUR_KEY_PASSWORD
```

## 3. Build the Signed Android App Bundle (`.aab`)

```powershell
cd C:\Users\User\DocViewer
.\gradlew.bat bundleRelease
```

The signed bundle is generated at:
`app\build\outputs\bundle\release\app-release.aab`

> Note: Before uploading to Google Play, ensure your `donation.properties` complies with Google Play's Payments policy (optional external links/donations for a 100% free app with no unlocked digital features; no in-app billing required).

## 4. Host Privacy Policy & Complete Play Console Checklist

- Enable **GitHub Pages** on this repository (`Settings → Pages → Branch: main, Folder: /docs`) to publish your Privacy Policy at:
  `https://kusal5094.github.io/DocViewer/privacy-policy.html`
- **Data Safety Form**: Declare no user data collected, no ads, and no tracking.
- **App Access / Closed Testing**: Personal Play Console accounts require 12 opted-in testers on a Closed Testing track for 14 days before Production access is unlocked.
