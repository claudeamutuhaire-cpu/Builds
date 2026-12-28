# Hunt Android

Standalone Kotlin Android client for the local Termux server at `127.0.0.1:8765`.

## Requirements

- JDK 17
- Android SDK Platform 35
- Android SDK Build Tools 35.0.0
- Gradle 8.11.1

The app uses the Android SDK and Kotlin Android plugin only. It has no AndroidX or third-party runtime dependencies.

## Features

- Chat, text-to-speech, status indicator and quick commands.
- Level 1 device actions: launch approved apps, open the dialer, torch, battery, volume and home.
- Autopilot accessibility actions: back, recents, notifications, tap text, type into an editable field, scroll and read visible screen text.
- Always-on microphone foreground service with a persistent notification and Stop action.
- Voice recognition is on-device only. Android 12 (API 31) or later and an installed on-device speech recognition service are required. On older Android versions Hunt keeps the microphone off rather than falling back to a potentially network-based recognizer.
- Microphone use requires explicit permission; notification permission is required on Android 13+ so the persistent Stop notification is visible.
- The accessibility service must be enabled manually in Android Settings > Accessibility > Hunt Autopilot.
- Recognized speech and chat messages are sent only to `http://127.0.0.1:8765/ask`. Health checks use `http://127.0.0.1:8765/health`.

## Build a debug APK

From this directory:

```bash
gradle --no-daemon :app:assembleDebug
```

The APK is created at:

```
app/build/outputs/apk/debug/app-debug.apk
```

The repository's GitHub Actions workflow also builds and uploads the debug APK on pushes to `app/hunt-android`.

## Install

Install `app/build/outputs/apk/debug/app-debug.apk` over the existing Hunt app. The application ID remains `com.boss.hunt`. If Android reports a signing-certificate mismatch, uninstall the previous debug build first, then install the new one.

## Server contract

- `GET http://127.0.0.1:8765/health`
- `POST http://127.0.0.1:8765/ask` with JSON `{"text":"hello hunt"}`

The app does not modify or start the Termux server. Chat history remains in memory only.
