# Hunt Whistle ARMv7 Proof of Concept

This is a separate Android test application. It does not replace or modify the existing Hunt app, Vosk recogniser, Termux server, or Hunt Core.

## Pinned inputs

- Cactus runtime: v4.0.0, Hugging Face revision `1a028f5a3972b67dd8d8752f882113d475e7ec4c`.
- Android runtime target: `android-armv7`.
- Native library SHA-256: `239979342f2b7806b743c745cc838290db092537a30eb65a5f0a4be75894ef2a`.
- Header SHA-256: `facefca17a0d5e715bd92a8b0ea272c1ac34a20a798003b1e691c8fba5ace6e2`.
- Whistle model: revision `d3ea19e0fe4f99fa7dfb9afa63070b1c6eacaff1`.
- Model SHA-256: `b6e02f048568ac5d01a2042556c658061e699acbc0aa2a1439f52f3d461dffeb`.

The workflow downloads the binary inputs at build time and verifies every SHA-256 before compiling. The large model and static library are not committed to Git.

## Build

Push this branch or manually run the **Build Whistle ARMv7 Proof of Concept** GitHub Actions workflow. Download the `Hunt-Whistle-ARMv7-PoC` artifact.

## Device test

1. Install the separate **Whistle Lab** APK on the ARMv7 Android phone.
2. Grant microphone permission.
3. Press **RECORD 6 SECONDS & TRANSCRIBE**.
4. Speak one short, clear sentence after recording begins.
5. Record the transcript, reported language and recognition time.
6. Repeat with the same sentences used for the Vosk comparison.

The app records 16 kHz mono PCM audio, converts it to float samples and passes it to the local Cactus runtime. Audio is not uploaded and the test app does not contact the Hunt Termux server.

## Scope and limitations

This first proof of concept tests native library loading, model loading, microphone capture and one-shot transcription. It does not yet integrate streaming recognition, command grammar, TTS, accessibility actions or the Hunt chat interface. It intentionally builds for `armeabi-v7a` only.

A successful APK build proves compilation and packaging, not that the native library will load or perform acceptably on the phone. Device results are required before any integration decision.
