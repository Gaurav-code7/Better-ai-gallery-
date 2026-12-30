# Contributing

## Ground rules
1. The pinned llama.cpp tag (`b13559`) is identical in `.github/workflows/android-ci.yml`, `.github/workflows/branch-apk.yml`, `.github/workflows/release.yml` and `scripts/fetch_llama_cpp.sh`. Do not bump it without compiling and running the on-device smoke test (`connectedDebugAndroidTest`).
2. Every change must keep the CPU APK building. The GPU APK is best effort.
3. No network calls at runtime. LocalMind is offline by design (except device voice/TTS services, the opt-in loopback API server, and user-invoked online skills, which are gated by `NetworkMonitor`).
4. Never commit a keystore, a signing password, or any other secret. Signing material lives only in GitHub Actions secrets (`KEYSTORE_*`).

## Local setup
```bash
bash scripts/fetch_llama_cpp.sh
bash scripts/fetch_tts_engine.sh   # optional: bundles Gaurav-code7/Tts_gen + ONNX Runtime Android
bash scripts/fetch_web_assets.sh
gradle :app:assembleDebug -PenableVulkan=false
```

Requires JDK 17, Android SDK 35, NDK 27.2.12479018, CMake 3.22.1.

## Project Structure
- `app/src/main/java/com/localmind/app/engine/` - `LlamaEngine`, `ModelStore`, `TtsEngine`, `SettingsStore`, `DeviceCapabilityGuard`
- `app/src/main/java/com/localmind/app/ui/` - `MainActivity` (chat, voice input, read-aloud, live voice loop), `SkillsSheet`, `SettingsDialog`
- `app/src/main/java/com/localmind/app/api/` - `LocalMindApiServer` (opt-in loopback server on `127.0.0.1:8080`, off by default)
- `app/src/main/java/com/localmind/app/skills/` - Offline/online skills, `SkillManager`, `SkillMediator`, `NetworkMonitor`
- `app/src/main/cpp/` - JNI bridges: `llama-jni.cpp` and optional `tts-jni.cpp` (`Tts_gen`)
- `app/src/main/assets/` - Offline web assets (KaTeX chat renderer)
- `app/src/androidTest/` - On-device engine smoke test
- `scripts/` - Build scripts (`fetch_llama_cpp.sh`, `fetch_tts_engine.sh`, `fetch_web_assets.sh`) and `verify_apk.sh`
- `.github/workflows/` - CI/CD workflows (CI, branch APKs, releases, keystore)

## Versioning and releasing

- `versionName`/`versionCode` in `app/build.gradle.kts` are the single source of truth. CI and release workflows read them; never hardcode a version in a workflow.
- **Small changes / testing builds:** Do not bump `versionName`/`versionCode` for every small fix. Push a prerelease/beta tag (e.g. `v2.1.0-beta.1`) — the Release workflow allows `-beta.*` / `-rc.*` suffixes matching the base `versionName` and marks them as GitHub prereleases.
- **Stable public releases:** Bump `versionCode` + `versionName`, add a matching `## X.Y.Z` section to `CHANGELOG.md`, then `git tag vX.Y.Z && git push origin vX.Y.Z`. The Release workflow builds and verifies the APKs, writes `SHA256SUMS.txt`, and publishes the GitHub Release.
- Stable signing (optional but recommended): run the **Generate Signing Keystore** workflow once, then set `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEYSTORE_ALIAS`, `KEY_PASSWORD` in repo secrets. Without them, release APKs are debug-signed and the release notes say so.

## Running the engine test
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
