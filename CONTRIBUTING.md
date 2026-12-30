# Contributing

## Ground rules
1. The pinned llama.cpp tag (`b13559`) is identical in `.github/workflows/android-ci.yml`, `.github/workflows/branch-apk.yml`, `.github/workflows/release.yml` and `scripts/fetch_llama_cpp.sh`. Do not bump it without compiling and running the on-device engine test (see "Running the engine test" below). Note there are two different test layers: CI never runs `connectedDebugAndroidTest` — automated CI builds the APKs and checks their contents with `scripts/verify_apk.sh`, while the instrumented engine test is a manual, on-device/emulator step run by a developer.
2. Every change must keep the CPU APK building. The GPU APK is best effort.
3. No network calls at runtime. LocalMind is offline by design (except device voice/TTS services, the opt-in loopback API server, and user-invoked online skills, which are gated by `NetworkMonitor`).
4. Never commit a keystore, a signing password, or any other secret. Signing material lives only in GitHub Actions secrets (`KEYSTORE_*`).

## Local setup
```bash
bash scripts/fetch_llama_cpp.sh
bash scripts/fetch_tts_engine.sh   # optional: bundles Gaurav-code7/Tts_gen + ONNX Runtime Android for the native TTS engine
bash scripts/fetch_web_assets.sh
gradle :app:assembleDebug -PenableVulkan=false
```

Without `fetch_tts_engine.sh` the build compiles no `libttsjni.so` and read-aloud uses the Android `TextToSpeech` fallback at runtime (`BuildConfig.TTS_COMPILED=false`).

Requires JDK 17, Android SDK 35, NDK 27.2.12479018, CMake 3.22.1.

## Project Structure
- `app/src/main/java/com/localmind/app/engine/` - llama.cpp engine and model store (`LlamaEngine.kt`, `ModelStore.kt`), plus `TtsEngine.kt` (native `Tts_gen` engine with Android `TextToSpeech` fallback), `SettingsStore.kt` (persisted generation settings) and `DeviceCapabilityGuard.kt` (RAM/CPU checks before heavy features)
- `app/src/main/java/com/localmind/app/ui/` - `MainActivity.kt` (chat, voice input, read-aloud, live voice loop, skills), `SkillsSheet.kt` (skills bottom sheet with connectivity gating) and `SettingsDialog.kt` (generation settings dialog)
- `app/src/main/java/com/localmind/app/api/` - `LocalMindApiServer.kt`: opt-in loopback-only API server (`127.0.0.1:8080`, off by default)
- `app/src/main/java/com/localmind/app/skills/` - skill system integrated into the UI (`SkillManager`, `SkillMediator` slash commands, `NetworkMonitor` online/offline gating; offline skills: calc/info/help, online skills: search/weather)
- `app/src/main/cpp/` - JNI bridges: `llama-jni.cpp` (llama.cpp) and `tts-jni.cpp` (optional `Tts_gen` native TTS engine, fetched by `scripts/fetch_tts_engine.sh`)
- `app/src/main/assets/` - Offline web assets (chat renderer)
- `app/src/androidTest/` - Manual on-device engine test (not run by CI; see above)
- `scripts/` - Build scripts and APK verification (`verify_apk.sh`, used by CI/release workflows)
- `.github/workflows/` - CI/CD workflows (ci, branch APKs, releases, keystore)

## Versioning and releasing

- `versionName`/`versionCode` in `app/build.gradle.kts` are the single source of truth. CI and release workflows read them; never hardcode a version in a workflow again.
- To release a stable version: bump `versionCode` + `versionName`, add a matching `## X.Y.Z` section to `CHANGELOG.md`, then `git tag vX.Y.Z && git push origin vX.Y.Z`. The Release workflow checks the tag against `versionName`, builds and verifies the APKs, writes `SHA256SUMS.txt`, and publishes the GitHub Release.
- Rolling betas: tag `vX.Y.Z-beta.N` (e.g. `v2.1.0-beta.3`) for a prerelease build of the current `versionName` — no version bump needed for small changes. Beta tags publish as GitHub prereleases and reuse the matching `## X.Y.Z` changelog section (if present). Reserve `versionCode`/`versionName` bumps for real stable public releases.
- Stable signing (optional but recommended): run the **Generate Signing Keystore** workflow once, then set `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEYSTORE_ALIAS`, `KEY_PASSWORD` in repo secrets. Without them, release APKs are debug-signed and the release notes say so.

## Running the engine test

Manual on-device/emulator test — it is **not** run by automated CI (CI reliance is on `scripts/verify_apk.sh` contents verification instead):
```bash
curl -L -o /tmp/smoke.gguf \
  https://huggingface.co/ggml-org/models/resolve/main/tinyllamas/stories15M-q4_0.gguf
adb push /tmp/smoke.gguf /data/local/tmp/smoke.gguf
adb shell chmod 644 /data/local/tmp/smoke.gguf
gradle :app:connectedDebugAndroidTest -PenableVulkan=false
```

## Reporting a device failure
Open the app, tap the model card, tap **Copy**, and paste the diagnostics into the issue. Without it a load failure cannot be diagnosed.

## Coding style
- Keep the JNI native table and the Kotlin class declarations in exact agreement
- All text crossing the JNI boundary uses UTF-16 to avoid corruption
- New UI features should follow the existing patterns (ViewBinding, lifecycleScope)
- Include tests for new features where possible
