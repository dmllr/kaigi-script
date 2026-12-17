# Kaigi Script

**Real-time meeting transcription, speaker separation, and translation for Android — fully on device.**

Package root: `com.eillance.kaigiscript`.

Kaigi Script records live meetings (or transcribes audio files) directly on your phone with open-source
speech recognition, speaker diarization, adaptive volume and noise handling, and optional real-time
machine translation between major languages. No cloud APIs, no accounts, no Google Play Services.

- Specification: [docs/requirements.md](docs/requirements.md)
- Architecture decisions: [docs/decisions/](docs/decisions/)
- Experiment background: [docs/research/japanese-meeting-asr-experiments.md](docs/research/japanese-meeting-asr-experiments.md)
- Measurements: [docs/measurements/](docs/measurements/)
- Development guide: [CLAUDE.md](CLAUDE.md)

## Features

- **Real-time meeting script** with live partial hypotheses and finalized utterances (~0.9 s median latency after a phrase ends).
- **Automatic volume (default ON):** causal speech-level AGC lifts quiet or distant speakers up to +40 dB without pumping room noise.
- **Automatic noise handling (default ON):** measures room SNR live and applies a lightweight neural denoiser (GTCRN) only to voice activity detection when noisy, keeping speech recognition accurate. Manual denoiser modes remain selectable in Settings with plain-English explanations.
- **Speaker separation:** online voice clustering during meetings with whole-meeting agglomerative refinement when stopped, plus tap-to-rename speakers.
- **Any-to-any auto-translation (togglable):** translates between major languages fully on device via OPUS-MT (with English pivot) and optional M2M100 418M, while keeping both the original and translated scripts.
- **Flexible saving & export:** save or share the original script, translated script, or both side by side from a confirmation dialog.
- **Japanese & multilingual models:** uses the empirically validated Japanese models (`parakeet-tdt_ctc-0.6b-ja`, SenseVoice Small, ReazonSpeech) and curated Accurate/Fast models for other major languages.
- **Private by design:** all audio and text stay on device; network is used only to download SHA-256-verified open-source models.
- **Open-source licenses screen:** complete component and model notices in **Settings -> About -> Open-source licenses**.

## Repository layout

```
_imported/                    third-party sources cloned by CMake (git-ignored)
docs/                         specification, ADRs, research, measurements
src/cmake/                    shared CMake: setup, import_remote, per-dependency lib*.cmake, patches
src/native-tests/             host-side GoogleTest project
src/tools/                    evaluation and catalog tools, never shipped
src/assets/                   shared assets (model catalog)
src/kaigi-script-android/     Gradle project
```

## Build

Prerequisites:

- JDK 17+ (Android Studio's bundled JetBrains Runtime works via `JAVA_HOME`).
- Android SDK with platform `android-37.0`, NDK `29.0.14206865`, and CMake `4.1.2`.
- On Windows: enable long paths (`LongPathsEnabled = 1`) and keep `TEMP` shorter than ~100 characters.

```bash
cd src/kaigi-script-android
./gradlew check                               # all tests, coverage gates, lint, license verification
./gradlew -Pkaigiscript.skipNative=true check # fast Kotlin/JVM/Robolectric check without NDK build
./gradlew assembleDebug                       # full APK including native JNI library
```

### Release signing

Create a git-ignored `keystore.config` at the repository root:

```properties
storeFile=path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

If absent, release builds warn and fall back to the debug keystore.
