# Publishing DocViewer to Google Play Store

This guide covers everything required to sign, bundle, and publish **DocViewer** (`com.kusal.docviewer`) on the Google Play Console.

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

Google Play requires `.aab` bundles for new apps (pass `-PplayStore=true` so off-Play bank transfer instructions are automatically stripped for Google Play review):

```powershell
cd C:\Users\User\DocViewer
.\gradlew.bat bundleRelease -PplayStore=true
```

The signed bundle is generated at:
`app\build\outputs\bundle\release\app-release.aab`

## 4. Configure Google Play Billing Product

In **Google Play Console → Monetize → Products → In-app products**:
1. Create a single **One-time in-app product**:
   - **Product ID**: `docviewer_pro_lifetime`
   - **Name**: `DocViewer Pro (Permanent Full Access)`
   - **Recommended Price**: **LKR 500** for Sri Lanka (and ~USD 1.49 / localized equivalent for other countries — no recurring subscriptions).

This exact Product ID is configured in `ProBillingManager.kt`, and Google Play automatically displays the user's local currency price in the app once published.

## 5. Host Privacy Policy & Complete Play Console Checklist

- Enable **GitHub Pages** on this repository (`Settings → Pages → Branch: main, Folder: /docs`) to publish your Privacy Policy at:
  `https://kusal5094.github.io/DocViewer/privacy-policy.html`
- **Data Safety Form**: Declare no document data collected; declare Google Play purchase history solely for Pro entitlement verification.
- **App Access / Closed Testing**: Personal Play Console accounts require 12 opted-in testers on a Closed Testing track for 14 days before Production access is unlocked.
