# CLAUDE.md — kaigi-script

**Kaigi Script** is an Android app that transcribes and translates meetings in real time, fully on
device. Package root: `com.eillance.kaigiscript`. Native library prefix: `kaigiscript`.

Read `docs/requirements.md` before making architectural changes. Decisions live as ADRs in
`docs/decisions/`, measurements in `docs/measurements/`, and research in `docs/research/`.

## Repository layout

```
├── README.md, CLAUDE.md, VERSION
├── docs/                         requirements.md, decisions/ (ADRs), measurements/, research/
├── _imported/                    third-party sources cloned by CMake (git-ignored)
└── src/
    ├── cmake/                    shared CMake: setup.cmake, import_remote.cmake, lib<name>.cmake, patches/
    ├── native-tests/             host-side GoogleTest project (outside Gradle)
    ├── tools/                    never shipped: catalog/evaluation scripts
    ├── assets/                   shared assets (models/catalog.json)
    └── kaigi-script-android/     Gradle project (shipped code + tests)
```

## Engineering standards

- **TDD — tests first, always:** write a failing test, verify it fails for the right reason,
  implement, refactor, and run the full relevant suite (`./gradlew check`).
- **Coverage gates (Kover):** `:core:*` >= 90% line & branch, `:data:*` >= 80% line & branch.
- **No cloud / no Google Play Services / no analytics.** ONNX Runtime telemetry is stripped.
- **Localization ready:** every user-facing UI string lives in `res/values/strings.xml`.
- **Friendly naming:** never expose raw internal model/algorithm IDs (`dpdfnet`, `gtcrn_vad`, etc.)
  in UI without plain-language labels and short explanations.
- **Error handling:** fail explicitly with typed errors; validate downloaded files (SHA-256) and
  JNI boundaries.
- **Git:** small Conventional Commits (`feat:`, `fix:`, `test:`, `refactor:`, `build:`, `docs:`)
  only when tests pass. Never commit secrets, `local.properties`, `keystore.config`, model weights,
  or private audio/transcripts. Never push.
