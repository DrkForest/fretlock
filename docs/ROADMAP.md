# Roadmap

1. **Skeleton & Gradle:** перевірити локальний SDK/Gradle wrapper, створити `settings.gradle.kts`, `app/build.gradle.kts`, `AndroidManifest.xml`.
2. **DSP Core:** реалізувати `NoteUtils.kt` і `PitchDetector.kt` + unit-тести на синусоїдах/акордах.
3. **Audio Pipeline:** `AudioEngine.kt` з безпечним fallback для `UNPROCESSED` -> `MIC` та `44100` -> `48000`.
4. **UI & Lifecycle:** `TunerScreen.kt` і `MainActivity.kt` з `RECORD_AUDIO` та `FLAG_KEEP_SCREEN_ON`.
5. **APK & Device Test:** `./gradlew assembleDebug` -> `adb install -r` -> тест на 6/8-струнній гітарі та басу.
