# Hunt Android

Standalone Kotlin Android client for the local Termux server at `127.0.0.1:8765`.

## Requirements

- JDK 17
- Android SDK Platform 35
- Android SDK Build Tools 35.0.0
- Gradle 8.9

The app uses only the Android SDK and Kotlin Android plugin. It has no AndroidX or third-party runtime dependencies.

## Build a debug APK

From this directory:

```bash
gradle --version
gradle --no-daemon :app:assembleDebug
```

The APK is created at:

```
app/build/outputs/apk/debug/app-debug.apk
```

For Android Studio, open this directory as a project, allow Gradle sync, then run **Build > Build Bundle(s) / APK(s) > Build APK(s)**.

## Install

Enable installation from the file manager or browser used to open the APK, then install `app/build/outputs/apk/debug/app-debug.apk`.

## Server contract

- `GET http://127.0.0.1:8765/health`
- `POST http://127.0.0.1:8765/ask` with JSON `{"text":"hello hunt"}`

The app does not modify or start the Termux server. It keeps chat history in memory only.
