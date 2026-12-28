# FretLock

Fast, lightweight, offline-only chromatic tuner for Android built with pure Kotlin DSP and Jetpack Compose. No third-party audio frameworks, no ads, no analytics.

**Status:** MVP complete (build & JVM unit tests passing; device field-testing pending).

## Features (MVP)
- **Real-time pitch detection:** Pure Kotlin YIN algorithm with parabolic interpolation, RMS noise gate, and 3-frame median smoothing (`35–1500 Hz`, tuned for guitar/bass down to low `E1` / `B1` / `E2`).
- **Safe audio pipeline:** `AudioRecord` (PCM 16-bit mono) with automatic fallback: `UNPROCESSED@44100` → `MIC@44100` → `UNPROCESSED@48000` → `MIC@48000`.
- **Minimalist dark UI:** Large note/octave readout, `-50` to `+50` cents meter, and color feedback (`±3¢` green, `±15¢` amber, beyond coral).
- **Clean lifecycle:** Runtime `RECORD_AUDIO` permission handling with fallback screen, stops capture in background, keeps screen awake only while active.

## Tech Stack
- **Language:** Kotlin
- **UI:** Jetpack Compose (Material 3)
- **Audio:** `android.media.AudioRecord` (no TarsosDSP / FFmpeg)
- **SDK:** `minSdk 26`, `targetSdk 37`
- **Build:** Gradle CLI (memory-conservative config for low-RAM machines)

## Project Structure

    app/src/main/java/com/drkforest/fretlock/
    ├── audio/
    │   ├── AudioEngine.kt     # AudioRecord lifecycle, fallbacks, StateFlow
    │   ├── NoteUtils.kt       # Frequency ↔ note/octave/cents (A4 = 440 Hz)
    │   └── PitchDetector.kt   # Pure Kotlin YIN pitch detector
    ├── ui/
    │   └── TunerScreen.kt     # Dark-theme Compose UI
    └── MainActivity.kt        # Permissions, lifecycle, screen wake lock

## Build & Test

### Run unit tests (JVM, no emulator needed)

    ./gradlew test

Currently **29/29 tests passing** (`NoteUtils`, `PitchDetector`, `AudioEngine`, accuracy classification).

### Build debug APK

    ./gradlew assembleDebug

Output: `app/build/outputs/apk/debug/app-debug.apk`

### Install on device via ADB

    adb install -r app/build/outputs/apk/debug/app-debug.apk

## Documentation
- [`docs/SPEC.md`](docs/SPEC.md) — technical specification and constraints
- [`docs/ROADMAP.md`](docs/ROADMAP.md) — MVP milestones

## Next Steps
- [ ] Manual device testing on 6/8-string guitar and bass (`E1` / `B1` / `E2` response, silence decay, backgrounding)
- [ ] Fine-tune noise gate threshold and median smoothing window based on real mic noise
- [ ] Add screenshot / short GIF of the running app
