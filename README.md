# DjezzyShakeControl

Lightweight native Android Java overlay controller (no root required, no AndroidX/third-party dependencies) to replace MacroDroid for controlling an existing root background script on an Android VM.

## Specs
- `minSdk 24`, `targetSdk 34`, `compileSdk 34`
- Pure Android framework APIs (Java 8)
- Foreground service type: `specialUse` (Android 14 compliant)

## Features
- **MainActivity**:
  - Requests `SYSTEM_ALERT_WINDOW` ("Display over other apps") and `POST_NOTIFICATIONS` (Android 13+).
  - Start/Stop toggle for the foreground `OverlayService` (with a minimal persistent notification + Stop action).
  - Persistent `SharedPreferences` settings:
    - Trigger file path (default: `/data/local/tmp/shake_ipc/trigger70`)
    - Log file path (default: `/data/local/tmp/auto70.log`)
    - Offer match keyword (default: `[+] Found IMTIYAZ 70`)
    - Done/Stop keyword (default: `Reached`)
    - Target app package (default: `com.djezzy.internet`)
  - **Test Alarm** button (plays default alarm ringtone + vibration for ~10s, tap again to stop).
- **OverlayService**:
  - Draggable circular floating **`70`** button (orange/red when idle, green while running/recent log activity).
  - Tap **`70`** to dismiss an active alarm, or launch the target app and touch/create the trigger file (no `su`).
  - Long-press **`70`** to open `MainActivity`.
  - Translucent floating log pill above the button showing the last 2 lines of the log file (refreshed every 1s on a background `HandlerThread`). Tap pill to collapse/expand (or dismiss an active alarm).
- **Alarm Trigger**:
  - Tails only *new* bytes appended after service start / last trigger tap (never re-triggers on old lines).
  - Case-insensitive substring match for the offer keyword rings the default alarm (`RingtoneManager`, looping ~10s or until dismissed) and vibrates (`Vibrator`/`VibrationEffect`).
  - Case-insensitive substring match for the done/stop keyword switches the button back to idle without ringing.

## Building
### Option 1: GitHub Actions (recommended if no local Android SDK)
Push this repo to GitHub. `.github/workflows/build.yml` builds `app-debug.apk` with JDK 17 + Gradle 8.7 + Android SDK and uploads it as the `DjezzyShakeControl-debug-apk` artifact.

### Option 2: Local build
Install JDK 17 and Android SDK (platform 34 + build-tools). Then:
```bash
gradle wrapper --gradle-version 8.7   # once, if gradle-wrapper.jar is missing
./gradlew assembleDebug
```
APK output: `app/build/outputs/apk/debug/app-debug.apk`

## VM note
Make sure the root background script sets permissive permissions on the IPC directory/trigger file and log file so an unprivileged app can touch the trigger and read the log (e.g., `chmod 777 /data/local/tmp/shake_ipc` and `chmod 666 /data/local/tmp/auto70.log`).
