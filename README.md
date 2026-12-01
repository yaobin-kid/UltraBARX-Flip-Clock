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
`applicationId` `com.flip.screensaver`, `versionName 1.0.3`, `versionCode 3`.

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

## Notes

- Background images are uploaded from the browser page only; the on-device settings panel hides
  those controls.
- The HTTP server is bound to all interfaces on the assigned port, so it is reachable by any
  device on the LAN. Turn off the plugin service or restrict the network if that is not desired.
