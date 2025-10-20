# WifiSaver (chan)

WifiSaver is an Android app (Kotlin) to generate and share Wi‑Fi QR codes. On rooted devices, it can read saved Wi‑Fi configurations to auto‑fill SSID, security, and password.

## Features
- Generate Wi‑Fi QR codes (WPA/WEP/Open, hidden support)
- Auto‑fill current SSID
- List saved networks
  - Root mode: reads `/data/misc/wifi/WifiConfigStore.xml` and `wpa_supplicant.conf` to auto‑fill password/security
  - Non‑root: Android 9 and below can list SSIDs (no password)
- Share QR as PNG
- Show/hide password, entity/quote cleanup

## Requirements
- Android 7.0+ (minSdk 24)
- Root access optional (for auto password)

## Build
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`

## Privacy & Security
- No network calls; all processing is local.
- Root mode only reads system Wi‑Fi config files to extract your own saved credentials.

## License
MIT
