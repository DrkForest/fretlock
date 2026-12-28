# Roadmap

1. **Skeleton & Gradle:** перевірити локальний SDK/Gradle wrapper, створити `settings.gradle.kts`, `app/build.gradle.kts`, `AndroidManifest.xml`.
2. **DSP Core:** реалізувати `NoteUtils.kt` і `PitchDetector.kt` + unit-тести на синусоїдах/акордах.
3. **Audio Pipeline:** `AudioEngine.kt` з безпечним fallback для `UNPROCESSED` -> `MIC` та `44100` -> `48000`.
4. **UI & Lifecycle:** `TunerScreen.kt` і `MainActivity.kt` з `RECORD_AUDIO` та `FLAG_KEEP_SCREEN_ON`.
5. **APK & Device Test:** `./gradlew assembleDebug` -> `adb install -r` -> тест на 6/8-струнній гітарі та басу.

### MVP Update: Audio Input Reliability
- [x] `FretLockAudio` diagnostics, automatic `UNPROCESSED -> MIC` fallback, and pre-gate `dBFS` level meter.
- [x] Fail-safe exit on negative `AudioRecord.read()` results.
- [x] Adaptive `NoiseFloorTracker` with hysteresis (`open`/`hold` thresholds) for quiet acoustic bass and varying Android HALs.

### Post-MVP (v1.1)
- [ ] Manual sensitivity slider in settings and optional per-device noise profile persistence.

### MVP Update: Bass Sustain & Stability
- [x] Add gate hang time (hold timer) and pitch grace window in `AudioEngine` / `NoiseFloorTracker`.
- [x] Block/dampen upward `noiseFloor` adaptation while `gateOpen == true`.
- [x] Add short median smoothing for `pitch`.
- [ ] Re-verify sustain hold, grace window and median smoothing on unplugged electric bass (Moto Edge 50 Neo).

### MVP Update: Minimal Meter & Gate Controls
- [x] Restyle signal meter in `TunerScreen` to match minimalist UI with optional threshold marker.
- [x] Add Discord-style gate controls (`enabled`, `AUTO`/`MANUAL`, `manualThresholdDb` slider) in `AudioEngine`/state and compact sheet.
- [ ] Verify unplugged bass (especially low strings) and re-test on Moto Edge 50 Neo.
