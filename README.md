# FretLock

Offline chromatic tuner for Android built with pure Kotlin DSP and Jetpack Compose. Status: `MVP` (63 JVM unit tests passing, in daily field testing on Moto Edge 50 Neo).

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?style=flat-square&logo=kotlin)
![Jetpack Compose](https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=flat-square&logo=jetpackcompose)
![minSdk](https://img.shields.io/badge/minSdk-26-3DDC84?style=flat-square&logo=android)

<p align="center">
  <img src="docs/fretlock-test.jpg" alt="FretLock tuner screen on Moto Edge 50 Neo" width="320" style="border-radius: 16px; border: 1px solid #30363d;">
</p>

## Quick start

```bash
JAVA_HOME=/opt/android-studio/jbr ./gradlew test assembleDebug --console=plain
```

Install on device:

```bash
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.drkforest.fretlock/.MainActivity
```

## How it is built

* **Pitch detection:** Pure Kotlin YIN algorithm (`35–1500 Hz`, 4096-sample frames) with grace-window stabilization and median smoothing; no third-party DSP libraries.
* **Audio pipeline:** `AudioRecord` with `UNPROCESSED -> MIC` fallback (`44100` / `48000 Hz`), silent-source probe, and clean lifecycle/wake-lock handling.
* **Noise gate:** Supports `AUTO` (adaptive EMA noise floor), `MANUAL` (`-85..-20 dBFS`), or off, with hysteresis and a `400 ms` hang time persisted in `SharedPreferences`.
* **UI:** Dark Compose tuner with cents meter, signal bar, threshold marker, and bottom-sheet gate controls.

## Limitations

* Still a personal test build; broader multi-device validation and future polish are open.
* No ads, analytics, or cloud sync by design.

## Docs & License

* Specs and milestones: [`docs/SPEC.md`](docs/SPEC.md), [`docs/ROADMAP.md`](docs/ROADMAP.md)
* License: MIT