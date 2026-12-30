# Changelog

All notable changes to LocalMind are recorded here. Dates are release dates.

## 2.1.0 — 2026-12-30

Voice input and read-aloud, finished and wired into the UI, plus the skills and local-API groundwork made compilable, and a proper release pipeline publishing APKs to GitHub Releases.

### Added
- **Voice input**: microphone button on the composer using Android `SpeechRecognizer` (with runtime `RECORD_AUDIO` permission handling). Recognised and partial text lands in the composer for review before sending.
- **Read-aloud (TTS)**: listen button reads the latest assistant reply using Android `TextToSpeech`, with markdown symbols stripped; tap again to stop, and speaking stops automatically when a new message is sent.
- **Local API server (experimental)**: localhost HTTP API on port 8080 (`GET /api/v1/health`, `POST /api/v1/chat`) serving the loaded model via NanoHTTPD, with generation serialised against the chat UI's engine use.
- **Skills system (groundwork)**: calculator, device info, web search, weather (wttr.in) and help skills, a `SkillManager` registry, and a keyword-based `SkillMediator` (AUTO / MANUAL / PROMPT). Compiles as a library; not yet invoked from the chat UI.
- **Release workflow**: pushing a `vX.Y.Z` tag now builds signed release APKs (CPU required, GPU best effort), verifies them with `scripts/verify_apk.sh`, generates `SHA256SUMS.txt`, and publishes a GitHub Release with these notes. Optional stable signing via `KEYSTORE_*` secrets; the keystore generator workflow no longer ships a hardcoded password.
- GitHub release-notes configuration (`.github/release.yml`) and release badges in the README.

### Changed
- Version numbers aligned everywhere: `app/build.gradle.kts` is the single source of truth (`versionCode 210`, `versionName 2.1.0`); CI and release workflows read `versionName` instead of carrying their own copies, and the release workflow fails if the git tag disagrees.
- Branch APK workflow now fetches the same pinned llama.cpp tag (`b13559`) as main CI instead of a stale `v1.1.1`.
- Gradle wrapper updated from 8.4 (below the minimum for AGP 8.7.3, so local `./gradlew` builds failed) to Gradle 8.9 with a verified distribution checksum.
- Microphone/listen vector drawables corrected (their icon paths were swapped) and completed to proper Material shapes.

### Fixed
- Skills package did not compile: duplicate `Skill`/`SkillManager` declarations in two files, nonexistent imports (`FlowChannel`, unimported `CoroutineScope`), and `executeSkill` returning a `Job` where a `Flow` was declared.
- Local API server did not compile: it referenced a nonexistent `MainActivity.engineInstance`, used a wrong NanoHTTPD response API, and read the request body from a non-existent session property. It now receives the shared `LlamaEngine` directly and counts tokens correctly.
- `SkillMediator` number extraction called a non-existent `String.regex(...)` extension.
- `WeatherSkill` built a mock response and never emitted it; it now performs a real wttr.in request off the main thread.
- Documentation drift: README claimed llama.cpp `b6000` and an emulator CI test that does not run; both now describe the actual pipeline (pin `b13559`, contents verification).

## 2.0.0

Complete rebuild. The previous `GGUF Lite` builds failed to load models on device and the chat input was hidden by the keyboard.

### Added
- On-emulator CI test that loads a real GGUF model and generates tokens before any artifact is published.
- Model card UI with accelerator selector, live token statistics and a diagnostics sheet.
- Edge-to-edge inset handling so the composer sits directly above the keyboard at every API level.
- Free-space and copy-length verification during model import.
- Progressive load fallback: requested placement, then a smaller context, then CPU.

### Changed
- Renamed to LocalMind, application id `com.localmind.app`.
- JNI methods are bound with `RegisterNatives` instead of symbol mangling, removing an entire class of link failures.
- Text crosses the JNI boundary as UTF-16, so emoji and non-Latin scripts are no longer corrupted.
- Repository restructured with `scripts/`, documentation and a single CI workflow.

### Fixed
- `NewStringUTF` received four-byte UTF-8 sequences, which is invalid modified UTF-8 and corrupted supplementary characters.
- A load failure reported a generic message instead of the native reason.
- The chat input was covered by the soft keyboard.
- The toolbar overlapped the status bar.
