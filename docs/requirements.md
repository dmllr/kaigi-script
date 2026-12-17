# Requirements — Kaigi Script

Android app (`com.eillance.kaigiscript`) that transcribes and translates live meetings fully on
device, with speaker separation and adaptive audio front-end.

## Core requirements

1. **Real-time meeting transcription**:
   - Captures live microphone audio in a foreground service (`microphone` type) so long meetings
     continue with the screen off.
   - Displays live partial hypotheses while speaking and finalized utterances shortly after pauses.
   - Supports transcribing local audio files (e.g., `.m4a`, `.wav`, `.mp3`, `.ogg`).
   - Optionally saves raw 16 kHz WAV audio locally.
2. **Adaptive audio front-end**:
   - **Auto volume** (causal speech-level AGC): togglable in Settings, **default ON**.
   - **Auto denoising** (live SNR monitoring + VAD-only GTCRN below 16 dB): togglable in Settings,
     **default ON**. Manual denoiser overrides remain available with plain-language explanations.
3. **Speaker separation**:
   - Live online clustering during recording, refined with whole-meeting agglomerative clustering
     at stop; speakers are renamable by tapping their labels.
4. **Any-to-any auto-translation across major languages**:
   - Covers major world languages (no requirement to cover minor/low-resource languages).
   - **Togglable** in Settings (and surfaced on the meeting screen).
   - **Keeps both scripts**: every utterance preserves both original text and translated text.
   - **Save/export confirmation popup**: when saving or sharing a meeting that has translations,
     asks the user whether to export the original script, the translated script, or both.
5. **Model selection**:
   - **Japanese**: exact models validated in the Japanese meeting experiments (`parakeet-tdt_ctc-0.6b-ja`
     Accurate, `SenseVoice Small` Fast, `ReazonSpeech Zipformer ja-en` Ultra-fast/Low-power).
   - **Other major languages**: educated-guess Accurate and Fast selections derived from the
     Japanese experimental findings (ADR-0004).
6. **UI and accessibility**:
   - Material 3 with dynamic color, light and dark themes.
   - Floating pill bottom bar adapted from `screen-translate` with 4 tabs:
     **Meeting**, **History**, **Models**, **Settings**.
   - English UI backed entirely by Android string resources (`res/values/strings.xml`) and
     `locales_config.xml` for drop-in future multilingual localization.
   - Plain-language names and short explanations for all algorithms, models, and libraries (never
     bare internal identifiers such as `dpdfnet` or `gtcrn_vad`).
   - Dedicated **Open-source licenses** screen under Settings -> About.
7. **Privacy and production readiness**:
   - 100% on-device inference; no cloud APIs, no analytics, no Google Play Services / ML Kit.
   - ONNX Runtime telemetry removed at manifest merge time; backup/transfer excluded via
     `data_extraction_rules.xml`.
   - All model downloads verified against pinned SHA-256 checksums into app-private `noBackupFilesDir`.
   - Strict TDD, Kover coverage gates, release signing support (`keystore.config`), R8/ProGuard.
