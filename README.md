# FretLock

Fast, lightweight, offline-only chromatic tuner for Android built with pure Kotlin DSP and Jetpack Compose. No third-party audio frameworks, no ads, no analytics.

**Status:** MVP complete (build & 63 JVM unit tests passing; physical-device field testing pending).

## Features

- **Real-time pitch detection:** Pure Kotlin YIN algorithm with parabolic interpolation (`35–1500 Hz`, 4096-sample frames, 3-frame median smoothing), tuned for guitar and bass down to low `E1` / `B1` / `E2`. Core YIN math in `PitchDetector.kt` is kept separate from gating and pitch stabilization.
- **Safe audio pipeline:** `AudioRecord` (PCM 16-bit mono) with same-rate `UNPROCESSED -> MIC` fallback and candidate order `UNPROCESSED@44100` -> `MIC@44100` -> `UNPROCESSED@48000` -> `MIC@48000`. Silent `UNPROCESSED` sources fall back to `MIC` after an 8-frame probe; negative `readResult` exits cleanly to an `Error` state and clears pitch/level state.
- **Adaptive noise gate:** `NoiseFloorTracker` tracks ambient noise with an asymmetric EMA, applies open/hold hysteresis, keeps the gate open for a 400 ms hang time so decaying bass notes do not drop out, and blocks upward `noiseFloor` adaptation while `gateOpen == true`.
- **Pitch stabilization:** `PitchStabilizer` holds the last valid pitch across a 2-frame grace window and applies 3-frame median smoothing; resets when the gate closes.
- **Minimalist dark UI:** Large note/octave readout, `-50` to `+50` cents meter, tuning colors (`±3¢` green, `±15¢` amber, beyond red), and a thin green pre-gate signal bar with a threshold marker and muted fill (`0.35f` alpha) when the gate is closed.
- **Adaptive app icon:** `#0D0D0D` background with centered white `FL` letters and gray string foreground layers (~66% safe zone), legacy/round PNG mipmaps, and a monochrome layer for Android 13+ themed icons.
- **Clean lifecycle:** Runtime `RECORD_AUDIO` permission handling with fallback screen, stops `AudioRecord` in background, and keeps the screen awake only while active.

## Noise Gate Controls

Gate settings live in a compact bottom sheet opened from the gear icon (`contentDescription = "Налаштування гейту"`) on the tuner screen.

- **Disabled (`enabled = false`):** Frames bypass RMS gating and go directly to `PitchDetector`; the negative `readResult` fail-safe remains active.
- **AUTO (`GateMode.AUTO`, default):** `NoiseFloorTracker` derives open/hold thresholds from ambient noise with hysteresis and 400 ms hang time.
- **MANUAL (`GateMode.MANUAL`):** A user-defined threshold in dBFS (`-85..-20 dBFS`, default `-65 dBFS`) is converted to RMS and applied with hysteresis and 400 ms hang time.
- **Persistence:** `enabled`, `mode`, and `manualThresholdDb` are stored locally via `NoiseGateConfigStore` (`SharedPreferences`) and restored on startup/session restore.
- **Threshold state & meter:** The effective threshold is exposed to the UI in dBFS (or `null` when disabled) for the marker; the meter shows pre-gate `dBFS` over `-90..0 dBFS`.

## Tech Stack

- **Language:** Kotlin
- **UI:** Jetpack Compose (Material 3)
- **Audio:** `android.media.AudioRecord` (no TarsosDSP / FFmpeg)
- **Persistence:** `SharedPreferences` via `NoiseGateConfigStore`
- **SDK:** `minSdk 26`, `targetSdk 37`
- **Build:** Gradle CLI (memory-conservative config for low-RAM machines)

## Project Structure

    app/src/main/java/com/drkforest/fretlock/
    ├── audio/
    │   ├── AudioEngine.kt          # AudioRecord lifecycle, fallbacks, capture loop, StateFlow
    │   ├── NoiseFloorTracker.kt    # Adaptive EMA noise floor, hysteresis, 400 ms hang
    │   ├── NoiseGate.kt            # NoiseGateConfig, GateMode (AUTO/MANUAL), dBFS ↔ RMS
    │   ├── NoiseGateConfigStore.kt # SharedPreferences persistence and safe config parsing
    │   ├── NoteUtils.kt            # Frequency ↔ note/octave/cents (A4 = 440 Hz)
    │   └── PitchDetector.kt        # Pure Kotlin YIN pitch detector
    ├── ui/
    │   └── TunerScreen.kt          # Dark-theme Compose UI, signal meter, gate sheet
    └── MainActivity.kt             # Permissions, lifecycle, screen wake lock, gate settings

    app/src/main/res/
    ├── mipmap-anydpi-v26/          # Adaptive icon XMLs (launcher + round)
    ├── mipmap-{m,h,xh,xxh,xxxh}dpi/ # Legacy, round, foreground and monochrome PNGs
    └── values/ic_launcher_background.xml

## Build & Test

### Run unit tests and build debug APK

    JAVA_HOME=/opt/android-studio/jbr ./gradlew test assembleDebug --console=plain

Currently **63/63 JVM unit tests passing** (`AudioEngine`, `NoiseGate`, `NoiseGateConfigStore`, `NoiseFloorTracker`, `PitchStabilizer`, `PitchDetector`, `NoteUtils`, and `TunerScreen` logic).

Output: `app/build/outputs/apk/debug/app-debug.apk`

### Install and verify on device via ADB

    export PATH="$HOME/Android/Sdk/platform-tools:$PATH"
    adb install -r -t app/build/outputs/apk/debug/app-debug.apk
    adb shell am force-stop com.drkforest.fretlock
    adb shell am start -n com.drkforest.fretlock/.MainActivity
    adb logcat -s FretLockAudio

The `FretLockAudio` log reports `noiseFloor`, `openThreshold`, `holdThreshold`, `gateEnabled`, `gateMode`, `effectiveThresholdDb`, and `gateOpen` along with capture diagnostics.

## Documentation

- [`docs/SPEC.md`](docs/SPEC.md) — technical specification and constraints
- [`docs/ROADMAP.md`](docs/ROADMAP.md) — MVP milestones
