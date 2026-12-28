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

## Audio Input & Adaptive Noise Gate (MVP Update)

- **Source fallback:** `UNPROCESSED -> MIC` (same sample rate). If `UNPROCESSED` produces silent frames below its expected threshold during the initial check window (8 frames), `AudioEngine` automatically falls back to `MIC`.
- **Adaptive noise gate (Schmitt trigger with hysteresis):** Replaces the rigid fixed `RMS_THRESHOLD` with a dynamic `NoiseFloorTracker`:
  - Tracks ambient noise floor using an asymmetric EMA (drops quickly on quiet frames, rises slowly on loud frames).
  - Applies hysteresis: `openThreshold` to start note detection, lower `holdThreshold` to sustain decaying bass notes.
  - Ensures reliable acoustic bass and voice capture across Android devices with varying microphone/HAL sensitivities (validated on Moto Edge 50 Neo).
- **Pre-gate signal meter:** UI receives a logarithmic `dBFS` level (`-90..0 dBFS`) computed before the pitch gate so low-level inputs remain visible even when `pitch == null`.
- **Fail-safe read handling:** On `readResult < 0` (e.g., `ERROR_INVALID_OPERATION`), the capture loop stops cleanly, resets `pitch`/`signalLevel`, and sets engine status to `Error`.

## Sustain Hold, Pitch Grace & Noise-Floor Guard (MVP Update)

- **Gate hold / hang time:** When RMS drops below `holdThreshold`, keep the gate open for a short hang window (e.g., ~300–500 ms) so decaying bass notes do not drop out between frames.
- **Pitch grace window:** Do not reset `pitch` to `null` on isolated missed frames during an active note; hold the last valid reading briefly and clear only after consecutive misses.
- **Noise-floor protection:** Suppress or strongly dampen upward `noiseFloor` updates while `gateOpen == true` so sustained low-end notes do not raise their own threshold.
- **Low-end stability (optional/lightweight):** Short median smoothing (3–5 frames) to reduce octave jumps during attack/decay without changing core YIN math in `PitchDetector.kt`.

## Minimal Level Meter & Discord-Style Noise Gate (MVP Update)

- **Minimalist level meter:** Embedded as a thin, low-contrast signal bar integrated into `TunerScreen` (no heavy frames or debug clutter). Reflects pre-gate `dBFS` level, tints by gate/active state, and displays a subtle threshold marker when gating is active. Numeric `dBFS` stays hidden or secondary.
- **Noise gate controls (Discord-style):**
  - `enabled` (`Boolean`, default `true`): toggles RMS gating on/off. When off, frames pass to `PitchDetector` without RMS gating (keeping fail-safe exit on `readResult < 0`).
  - `mode` (`AUTO | MANUAL`, default `AUTO`):
    - `AUTO`: uses `NoiseFloorTracker` with hysteresis (`openThreshold` / `holdThreshold`) and `hangMs`.
    - `MANUAL`: uses a user-defined `manualThresholdDb` (e.g., `-85..-20 dBFS`, converted to RMS) plus `hangMs` for sustain.
- **Compact UI access:** Main tuner screen stays clean; controls (`On/Off`, `Auto/Manual`, `dBFS` slider) live in a compact bottom sheet or dialog.
