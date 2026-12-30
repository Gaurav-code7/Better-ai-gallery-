# Changelog

All notable changes to LocalMind are recorded here. Dates are release dates.

## 2.1.0 — 2026-12-30

Voice input and read-aloud finished and wired into the UI, the skills system integrated into the chat (sheet + slash commands) with connectivity gating, the local API server repaired and hardened, and a proper release pipeline publishing APKs to GitHub Releases. Includes the merged TTS-engine and skills/API integration work (PRs #4 and #5) and the generation-settings/live-voice integration from Gaurav-code7.

### Added
- **Voice input**: microphone button on the composer using Android `SpeechRecognizer` (with runtime `RECORD_AUDIO` permission handling). Partial results preview in the composer and the final result replaces them for review before sending.
- **Read-aloud (TTS)**: listen button reads the latest assistant reply through `TtsEngine` — the native `Tts_gen` ONNX engine with AudioTrack streaming when a model manifest is loaded, falling back cleanly to Android `TextToSpeech`. Long-press opens the Material 3 TTS settings popup (auto-read replies, speech speed, load a `Tts_gen` `manifest.json`).
- **Skills in the UI**: skills bottom sheet (toolbar icon) and slash commands (`/calc`, `/info`, `/help`, `/weather`, `/search`) backed by `SkillManager`/`SkillMediator`. Offline skills always run on-device; online skills are gated by `NetworkMonitor`, shown greyed out with a NET REQUIRED badge while offline.
- **Local API server (opt-in)**: HTTP API on `127.0.0.1:8080` (`GET /api/v1/health`, `POST /api/v1/chat`) serving the loaded model via NanoHTTPD. Off by default; binds to loopback only.
- **Generation settings**: gear-icon dialog for temperature, top-P, top-K, repetition penalty, max tokens, context size and an optional system prompt, persisted in `SettingsStore` and applied via a new native sampling control (`nativeSetSampling`); context-size changes reload the model.
- **Live voice conversation mode (opt-in, guarded)**: hands-free loop — mic auto-sends, TTS speaks the reply, mic restarts, with barge-in. Off by default; `DeviceCapabilityGuard` warns (RAM/cores/model size) before enabling it on weaker devices.
- **More offline skills + safety**: notes (local SQLite via `NotesDb`), unit/currency conversion and timer skills join the offline set; battery/thermal guards temper heavy work; TTS respects audio focus.
- **Backup, app lock, sharing**: versioned local JSON backup/restore of settings, notes and chat history; optional biometric/device-credential app lock (`AppLockManager`); share intent (`ACTION_SEND`) into the chat and launcher shortcuts; dedicated landscape layout; settings presets.
- **Chat WebView polish**: offline highlight.js syntax highlighting for code blocks (fetched by `scripts/fetch_web_assets.sh`), thinking indicator, copy-button feedback, expand/collapse, scroll hints and starter chips.
- **Release workflow**: pushing a `vX.Y.Z` tag now builds signed release APKs (CPU required, GPU best effort), verifies them with `scripts/verify_apk.sh`, generates `SHA256SUMS.txt`, and publishes a GitHub Release with these notes. Optional stable signing via `KEYSTORE_*` secrets; the keystore generator workflow no longer ships a hardcoded password.
- GitHub release-notes configuration (`.github/release.yml`) and release badges in the README.

### Changed
- Version numbers aligned everywhere: `app/build.gradle.kts` is the single source of truth (`versionCode 210`, `versionName 2.1.0`); CI and release workflows read `versionName` instead of carrying their own copies, and the release workflow fails if the git tag disagrees.
- Branch APK workflow now fetches the same pinned llama.cpp tag (`b13559`) as main CI instead of a stale `v1.1.1`.
- Gradle wrapper updated from 8.4 (below the minimum for AGP 8.7.3, so local `./gradlew` builds failed) to Gradle 8.9 with a verified distribution checksum.
- Microphone/listen vector drawables corrected (their icon paths were swapped) and completed to proper Material shapes.

### Fixed
- Skills package did not compile: duplicate `Skill`/`SkillManager` declarations in two files, nonexistent imports (`FlowChannel`, unimported `CoroutineScope`), and `executeSkill` returning a `Job` where a `Flow` was declared.
- Local API server did not compile and bound insecurely: it referenced a nonexistent `MainActivity.engineInstance`, used a wrong NanoHTTPD response API, and read the request body from a non-existent session property. It now receives the shared `LlamaEngine` via a provider, binds strictly to `127.0.0.1`, is off unless started, and counts tokens correctly.
- `SkillMediator` number extraction called a non-existent `String.regex(...)` extension.
- `WeatherSkill` built a mock response and never emitted it; it now performs a real wttr.in request off the main thread (online-gated like other network skills).
- TTS engine fetch pointed at ONNX Runtime **1.20.1, which does not exist on Maven Central (404)** and failed every CI/release build that fetched it; pinned to the published **1.20.0** instead. Voice-input availability now uses the correct `SpeechRecognizer.isRecognitionAvailable`, and the manifest declares the `RecognitionService` query required on API 30+.
- Documentation drift: README claimed llama.cpp `b6000` and an emulator CI test that does not run; both now describe the actual pipeline (pin `b13559`, contents verification).

## 2.0.0

Complete rebuild. The previous `GGUF Lite` builds failed to load models on device and the chat input was hidden by the keyboard.

### Added
- On-emulator CI test that loads a real GGUF model and generates tokens before any artifact is published. (Historical note: this automated emulator run was later replaced by `scripts/verify_apk.sh` contents verification in CI/release workflows, as recorded in the 2.1.0 notes above; the instrumented engine test remains available as a manual on-device check via `connectedDebugAndroidTest`.)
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
