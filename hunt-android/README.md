# Hunt Android — Operator build

Standalone Kotlin Android client for the local Termux server at `127.0.0.1:8765`.

## Device target

- Android 8.0+ (API 26+), including Android 10/API 29.
- JDK 17, Android SDK Platform 35, Build Tools 35.0.0, Gradle 8.11.1.
- Vosk Android 0.3.75 with the small English `vosk-model-small-en-us-0.15` model.
- APK ABIs: `armeabi-v7a` and `arm64-v8a`.

## Voice engine

Hunt uses Vosk locally at 16 kHz. Android SpeechRecognizer is not used. There is no online speech-recognition fallback. The CI build downloads the official small English model and packages it in the APK under `assets/model-en-us`; first use unpacks it into private app storage. The model is approximately 40 MB. Internet is needed to build/download the APK, but recognition works offline after installation.

Only completed Vosk results are sent as text to the local Termux endpoint `http://127.0.0.1:8765/ask`. Partial recognition results are ignored. Audio is not uploaded by Hunt. The microphone service pauses while a manual chat request or response is being handled.

## Existing features

- Chat, text-to-speech, status indicator and quick commands.
- Level 1 actions: approved app launch, dialer, torch, battery, volume and home.
- Level 2 accessibility actions: back, recents, notifications, tap text, type, scroll and read visible screen text.
- Foreground microphone service with persistent notification and Stop action.
- Saved microphone preference and a boot receiver that attempts to restore listening after restart. Android can restrict microphone foreground-service startup depending on OS version, permission state and device policy.

## Permissions and setup

1. Grant Microphone permission when enabling MIC.
2. Keep Hunt's foreground-service notification enabled so the listening state and Stop control remain visible.
3. Enable Hunt Autopilot manually in Android Settings → Accessibility → Hunt Autopilot for Level 2 actions.
4. Start the Termux server on the same phone. Hunt connects only to `127.0.0.1:8765`.

If microphone permission is revoked, Android blocks microphone use; re-grant it and start MIC again.

## Build a debug APK

From this directory:

```bash
gradle --no-daemon :app:assembleDebug
```

The Vosk model must exist at `app/src/main/assets/model-en-us` before building. GitHub Actions downloads and validates the model automatically.

APK output:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Install

Install the debug APK over the existing Hunt app. The application ID remains `com.boss.hunt`. If Android reports a signing-certificate mismatch, uninstall the previous debug build first.

## Local server contract

- `GET http://127.0.0.1:8765/health`
- `POST http://127.0.0.1:8765/ask` with JSON `{"text":"hello hunt"}`

Hunt does not modify or start the Termux server.
