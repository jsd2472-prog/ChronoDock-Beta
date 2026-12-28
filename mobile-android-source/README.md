# ChronoDock Studio Mobile — Open-Source Android Wrapper (mobile-v1.0.0-beta.2)

This folder contains the complete, unminified Android native wrapper source compiled into `ChronoDock-Studio-Mobile-1.0.0-beta.2.apk` so anyone can independently audit every line before installing.

## Security & Privacy Architecture
- **100% Offline Studio:** The UI (`mobile.html`, JS/CSS, and 20 TTF fonts) is bundled inside APK `assets/studio/` and served only from Android's local virtual host `https://appassets.androidplatform.net`. External WebView navigation is explicitly blocked in `shouldOverrideUrlLoading`.
- **Zero Public Internet / Zero Trackers / Zero Analytics:** `MainActivity.java` restricts the optional LAN Wi-Fi Sync bridge strictly to private home network IPs (`addr.isSiteLocalAddress() || addr.isLoopbackAddress()`). Every non-LAN IP or public domain is rejected with `SecurityException`.
- **Hardened WebView & Manifest (`beta.2`):**
  - `android:usesCleartextTraffic="false"` + `network_security_config.xml` (`cleartextTrafficPermitted="false"`)
  - `android:allowBackup="false"`
  - `setAllowFileAccess(false)`, `setAllowContentAccess(false)`, `MIXED_CONTENT_NEVER_ALLOW`
  - Zero `HttpURLConnection` usage (private-LAN-only TCP socket for Desktop ChronoDock pairing)
- **Minimal Permissions (Only 2):**
  - `INTERNET` — strictly for optional local home Wi-Fi sync with Desktop ChronoDock (blocked from reaching public IPs)
  - `CAMERA` (optional) — only requested at runtime if you tap "Scan QR" to pair with Desktop ChronoDock

## Prefer Zero Sideloading?
Use the identical offline Progressive Web App directly in Chrome or Safari with zero APK install:
**https://jsdconcepts.com/studio/**
