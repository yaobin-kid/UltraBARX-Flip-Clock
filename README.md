# UltraBARX Flip Clock

<p>
  <img src="docs/screenshots/app-icon.png" width="96" alt="Flip Clock app icon">
</p>

A 1424 × 280 landscape flip clock built as an HTML page, shipped as an Android screensaver
(屏保) for UltraBAR. The whole UI is a single `index.html` running inside a WebView — no native
layout code — while a small Android shell handles the screensaver protocol, settings storage and
a local HTTP server used to configure the clock from any browser on the same network.

![Flip clock](docs/screenshots/clock-default.png)

## Screenshots

| Custom wallpaper | Cyber theme |
| --- | --- |
| ![Clock with wallpaper](docs/screenshots/clock-wallpaper.png) | ![Cyber theme](docs/screenshots/clock-cyber.png) |

The settings panel is served to a desktop browser, so every control is a real mouse-friendly UI:

![Colors tab](docs/screenshots/settings-colors.png)

![Motion tab](docs/screenshots/settings-motion.png)

## Features

- **1424 × 280 flip clock** with per-digit flip animation, smooth 60 fps target
- **10 built-in themes** (Deep Space, Light, Aurora, Midnight, Cyber, Sunset, Gold, Minimal,
  Sakura, Custom) plus fully custom colors for background, accent, glow, digits and cards
- **Layout controls**: digit weight / size / glow, card size / gap / radius / opacity,
  colon size / style, flip speed
- **Effects**: halo, second pulse, scan line, grid — automatically disabled entries on old WebViews
- **Background image** upload with dim control, applied instantly
- **Settings live in `SharedPreferences`**, not in the WebView: survives reinstall of the page,
  cleared WebView data and process restarts
- **Two-way live sync**: changing anything in the browser page updates the running screensaver
  within a second, without reloading it
- **UltraBAR screensaver protocol 1** (`ULTRABAR_APP_TYPE=screensaver`), plus a
  `com.ultrabar.screensaver.action.STOP` receiver
- **UltraBAR plugin service** that exposes the configuration page on the debug port reported by
  `onRegisterSuccess` (`configServer.port`)
- **Tap anywhere to exit** the screensaver; the settings entry is intentionally hidden on device

## Device compatibility

The reference device is a 1424 × 280 bar display running Android 10 with **WebView 74**. Chromium
74 lacks several modern features, so the page detects it and degrades gracefully:

- `inset` is replaced with explicit `top/right/bottom/left`
- flex `gap` is emulated with margins (`.legacy` rules)
- heavy effects (`filter: blur()`, `backdrop-filter`, animated halos) are turned off
- expensive settings entries are hidden so the clock stays near 48 fps

Modern browsers (desktop preview) keep the full effects and layout.

## Project structure

```
index.html                     Single-file flip clock UI (the only UI source)
dsbridge.js                    DSBridge JavaScript 3.1.3
docs/                          Screensaver protocol / requirement documents
docs/screenshots/              README screenshots
app/
  src/main/java/com/flip/screensaver/
    ScreensaverActivity.java   Full-screen WebView host, lock-screen flags, idle wake lock
    ScreensaverBridge.java     DSBridge APIs: isNative, getVersion, close, toast,
                               loadSettings, saveSettings
    PluginService.java         UltraBAR plugin registration + foreground service
    WebUploadServer.java       Lightweight HTTP server for the configuration page
  src/main/assets/             Filled at build time from index.html and dsbridge.js
dsbridge/                      Vendored DSBridge-Android 3.0.0 sources (AAR unavailable)
```

## Build

Requirements: JDK 17, Android SDK 35, Gradle 8.13 (wrapper included).

```bash
./gradlew assembleDebug      # debug APK
./gradlew assembleRelease    # signed release APK (see below)
```

Release output: `app/build/outputs/apk/release/app-release.apk`
`applicationId` `com.flip.screensaver`, `versionName 1.0.6`, `versionCode 6`.

> Signing: the release keystore is **not** part of this repository. Copy
> `keystore.properties.example` to `keystore.properties` and fill in the local keystore path and
> passwords; that file is git-ignored and is only read by `app/build.gradle`. Without it the release
> build is produced unsigned.

## Configuring the clock from a browser

The app registers itself as an UltraBAR plugin service. When the host calls
`onRegisterSuccess`, the app receives `configServer.port` and starts an HTTP server on it:

```
http://<device-ip>:<port>/
```

Open that URL from any browser on the same LAN. The page is the same clock UI, with the settings
gear available; every change is pushed to the running screensaver immediately.

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/` | Clock page with settings |
| `GET` | `/api/settings` | Current settings JSON |
| `POST` | `/api/settings` | Save settings; screen updates live |
| `POST` | `/api/background` | Upload a `data:image/*` background |

Write endpoints accept same-origin requests and, optionally, a `sessionToken` passed by the host
(`?sessionToken=...`, `?token=...`, `X-Session-Token` header, or the `fp_token` cookie). Requests
from other origins must present the token.

## Settings storage

Settings are stored as one JSON document in `shared_prefs/flipclock.xml` (`settings.v2`):

- WebView reads them through `dsBridge.call('loadSettings')` on startup and merges them with
  defaults, falling back to `localStorage`
- Every change calls `saveSettings()`, which writes to the native store
  (and to `localStorage` as an offline fallback)
- Browser changes arrive over `POST /api/settings`; the native side persists the document and calls
  `webView.evaluateJavascript("window.applySettingsFromNative(...)")`
- If the screensaver is not running, the change is still persisted and applied on next launch

## Privacy Policy

**Last updated: 2026-12-02**

Flip Clock is a screensaver application. It is designed to work entirely on your own device and
does not collect, transmit, or sell any personal data.

### What the app stores

All data stays in the app's private storage on the device (`shared_prefs/flipclock.xml`):

| Data | Purpose | Where it goes |
| --- | --- | --- |
| Display settings (theme, colors, layout, effects, 12/24-hour, date format) | Restore your configuration | Device only |
| Optional background image you upload | Render the clock wallpaper | Device only |
| Nothing else | — | — |

No account, name, email, location, contacts, device identifiers, or usage statistics are collected.
The app contains no advertising, no analytics SDK and no third-party tracking.

### Network access

The app declares the `INTERNET` permission for one purpose only: to serve its own configuration
page to a browser on the **same local network** (LAN) through the UltraBAR plugin service.

- The built-in HTTP server is reachable only while the screensaver / plugin service is running and
  only on the local network interface.
- It serves the clock page, exposes the current settings and accepts settings or background image
  uploads. No data is sent to the internet or to the developer.
- Configuration writes are restricted to same-origin browser requests, or requests presenting the
  `sessionToken` issued by the UltraBAR host.
- When you use a browser page to configure the clock, the browser connects directly to the device;
  no intermediary server is involved.

### Permissions

| Permission | Why it is needed |
| --- | --- |
| `INTERNET` | Serve the local configuration page over LAN |
| `WAKE_LOCK` | Keep the screen on while the screensaver is displayed |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Keep the plugin registration and local configuration server alive |

The screensaver-related window flags (`showWhenLocked`, `turnScreenOn`) are used to display the
clock over the lock screen; they do not read or modify any personal data.

### Data retention and deletion

Settings and background images remain on the device until you change or clear them. You can erase
everything by clearing the app's storage in Android settings (*App info → Storage → Clear data*) or
by uninstalling the app. No backup is kept anywhere else, so deletion is immediate and permanent.

### Children's privacy

The app does not collect any information from anyone, including children under 13.

### Changes to this policy

If this policy changes, the updated version will be committed to this repository with a new
"Last updated" date.

### Contact

Questions about this policy can be raised through the repository's issue tracker:
<https://github.com/yaobin-kid/UltraBARX-Flip-Clock/issues>

## Notes

- Background images are uploaded from the browser page only; the on-device settings panel hides
  those controls.
- The HTTP server is bound to all interfaces on the assigned port, so it is reachable by any
  device on the LAN. Turn off the plugin service or restrict the network if that is not desired.
