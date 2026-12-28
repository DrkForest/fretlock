# Project: FretLock (Android Chromatic Tuner MVP)

## Goal
Build a fast, lightweight, offline-only chromatic tuner Android app with minimal latency and zero bloat, compilable to a debug APK via CLI (`./gradlew assembleDebug`).

## Hardware & Build Constraints
- Development machine: Linux Mint, 8 GB RAM.
- DO NOT assume an Android emulator is available. Build via Gradle CLI only.
- Keep `gradle.properties` memory-conservative (`org.gradle.jvmargs=-Xmx2048m`).
- Target minimal dependencies (no heavy audio frameworks like TarsosDSP or FFmpeg). Write pure Kotlin DSP.

## Tech Stack
- **Language:** Kotlin
- **UI:** Jetpack Compose (single screen, dark theme by default)
- **Min SDK:** 26 (Android 8.0)
- **Target/Compile SDK:** latest stable installed in local Android SDK
- **Audio API:** `android.media.AudioRecord` (PCM 16-bit mono, `UNPROCESSED` or `MIC`)

## Core Functional Requirements (MVP)
1. Request `RECORD_AUDIO` at runtime with a simple fallback if denied.
2. `PitchDetector.kt`: 44100 Hz (fallback 48000 Hz), buffer 4096, YIN/McLeod with parabolic interpolation, RMS noise gate, 35–1500 Hz, 3–5 frame smoothing.
3. `NoteUtils.kt`: equal temperament, `A4 = 440.0 Hz`, note + octave + Hz + cents (-50..+50).
4. `TunerScreen.kt`: dark theme (`#0D0D0D`/`#121212`), велика нота, шкала центів, кольори ±3 / ±15 / далі, `FLAG_KEEP_SCREEN_ON`.

## Architecture
- `app/src/main/java/com/drkforest/fretlock/audio/AudioEngine.kt`
- `app/src/main/java/com/drkforest/fretlock/audio/PitchDetector.kt`
- `app/src/main/java/com/drkforest/fretlock/audio/NoteUtils.kt`
- `app/src/main/java/com/drkforest/fretlock/ui/TunerScreen.kt`
- `app/src/main/java/com/drkforest/fretlock/MainActivity.kt`

## Definition of Done (MVP)
- [ ] Zero third-party DSP dependencies.
- [ ] `./gradlew assembleDebug` succeeds cleanly.
- [ ] Stops `AudioRecord` in background.
- [ ] Handles silence smoothly (`--` or короткий hold).
