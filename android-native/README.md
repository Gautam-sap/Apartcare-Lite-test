# ApartCare Lite for Android

A native Android app around the deployed ApartCare web app (same accounts and data). Android 10+.
Adds what a plain web wrapper lacks: report downloads, printing, sharing, file uploads, offline retry.

## Build on GitHub (nothing to install)
1. Copy `android-native/` and `.github/` into the root of your repository and push to the default branch.
2. Actions > "Build ApartCare Native Android APK" > Run workflow, and enter your web URL.
3. Download the artifact and install `app-debug.apk` on the phone.

## Build in Android Studio
Open the `android-native` folder, let it sync, then Build > Build APK(s).
To use another URL, add `webUrl=https://your-domain` to gradle.properties.

## Test on a phone before sharing
- [ ] Log in, close the app, reopen it
- [ ] Download Excel and report image, check the Downloads folder
- [ ] Print each report type (check layout)
- [ ] WhatsApp share
- [ ] Upload a receipt and an import .xlsx; download a template
- [ ] Back button and keyboard on forms
- [ ] Subscription payment, if Razorpay is enabled

## Release
The APK above is a debug build for testing. For Google Play, create a signed App Bundle
(Build > Generate Signed App Bundle) and keep the keystore safe. Raise `versionCode` for each update.
This replaces the Capacitor shell in `android-app/`; both use the same application ID.
