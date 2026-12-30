# ItachiUniverse-App

Ultra-lightweight (~3–4 MB) native-feel Android Kotlin WebView wrapper for the **Itachi Universe** React + FastAPI study portal.

## Features
- **Lean Native Shell**: AGP `8.5.2`, Kotlin `1.9.24`, Gradle `8.7`, Java `17`, `compileSdk 35`, `minSdk 24`, `targetSdk 35` — zero Jetpack Compose or Media3 bloat.
- **Edge-to-Edge Light Theme**: Warm off-white `#FAF7F7` with dark system bar icons, proper notch/gesture-bar insets, no scrollbars, no overscroll glow, no pinch-zoom.
- **Hardware Device ID (`DeviceId.kt`)**: Deterministic `SHA-256("itachi-universe|" + ANDROID_ID)` formatted as `XXXX-XXXX-XXXX` with `SharedPreferences` fallback.
- **Native JS Bridge (`window.ItachiNative`)**:
  - `isNative()` -> `true`
  - `deviceId()` -> `XXXX-XXXX-XXXX`
  - `versionCode()`, `versionName()`
  - `downloadFile(url, filename)` -> Android `DownloadManager` (with cookies & User-Agent)
  - `setScreenSecure(enabled)` -> dynamic `FLAG_SECURE`
  - `openExternalUrl(url)` -> opens Telegram/WhatsApp/external links
  - `toast(message)` -> native Android Toast
- **Fullscreen Video & Rotation**: Seamless landscape fullscreen via `WebChromeClient.onShowCustomView` without reloading the WebView.
- **Smart Back Navigation**: Fullscreen exit -> `window.__itachiNativeBack()` / WebView history -> Double-Back to Exit.

## GitHub Actions Auto-Build
1. Push this folder to a GitHub repository (`main` branch).
2. In **Settings → Secrets and variables → Actions**, set `WEB_APP_URL` (e.g., `https://your-app.onrender.com`) as a Variable or Secret.
3. Optional signing secrets: `RELEASE_KEYSTORE_B64`, `RELEASE_STORE_PASS`, `RELEASE_KEY_PASS`, `RELEASE_KEY_ALIAS` (if omitted, the workflow automatically generates a fallback keystore so the signed APK build always succeeds).
4. Download the signed `ItachiUniverse-v2.0.<run>.apk` from **Actions** or **Releases**.
