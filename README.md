# LocalMind

Run any llama.cpp-compatible `.gguf` model fully on your Android phone. No account, no network, no telemetry.

[![Android CI](https://github.com/officialprincekr/Better-ai-gallery-/actions/workflows/android-ci.yml/badge.svg)](https://github.com/officialprincekr/Better-ai-gallery-/actions/workflows/android-ci.yml)
[![Release](https://github.com/officialprincekr/Better-ai-gallery-/actions/workflows/release.yml/badge.svg)](https://github.com/officialprincekr/Better-ai-gallery-/actions/workflows/release.yml)

**Current release: 2.1.0** — see [CHANGELOG.md](CHANGELOG.md) and the [Releases page](https://github.com/officialprincekr/Better-ai-gallery-/releases).

Inspired by [Google AI Edge Gallery](https://github.com/google-ai-edge/gallery): a model card, an accelerator selector, live token statistics and a chat surface. LocalMind differs in two ways: it runs **GGUF** models through llama.cpp instead of LiteRT bundles, and it shows mathematics as real typeset equations instead of raw LaTeX.

## Features

| Area | What it does |
|---|---|
| Inference | llama.cpp (pinned tag `b13559`) compiled into the app, fully offline |
| Models | Any llama.cpp-compatible GGUF: Gemma, Llama, Qwen, Phi, Mistral |
| Prompt format | Uses each model's own chat template from GGUF metadata, falls back to ChatML |
| Accelerator | Selector: **CPU**, **GPU**, **CPU + GPU (balanced)** (GPU entries are only offered in the GPU build) |
| Degradation | Retries with a smaller context, then on CPU, and says what it did |
| Mathematics | `$...$`, `$$...$$`, `\(...\)`, `\[...\]` rendered as equations. Raw LaTeX is never shown |
| Copying | Copy LaTeX per equation, copy code per block, copy whole message |
| Import | Android file picker, with size verification and a free-space check |
| Diagnostics | Tap the model card: device, RAM, backends, model, exact error, one-tap copy |
| Statistics | Tokens generated and tokens per second |
| Voice input | Microphone button on the composer: speech-to-text via Android `SpeechRecognizer`, text lands in the composer ready to send |
| Read-aloud | Listen button speaks the last assistant reply via Android `TextToSpeech`; tap again to stop |
| Compatibility | Android 8.0+ (API 26), `arm64-v8a` and `x86_64` |

### Experimental groundwork

These parts are built and compile, but are not wired into the chat flow yet:

- **Skills** (`app/src/main/java/com/localmind/app/skills/`): a small skill system — calculator, device info, web search, weather (wttr.in), help — plus a keyword-based mediator (`SkillMediator`) with AUTO / MANUAL / PROMPT modes.
- **Local API server** (`app/src/main/java/com/localmind/app/api/`): when a model is loaded, LocalMind serves a tiny HTTP API on port 8080 for other apps on the device:
  - `GET /api/v1/health` → `{"status":"ok","modelLoaded":true,"engine":"llama.cpp"}`
  - `POST /api/v1/chat` with `{"prompt":"…","max_tokens":1024}` → `{"response":"…","tokens":123}`

  Treat the API as development groundwork, not a finished network surface: it is unauthenticated and binds on all interfaces via NanoHTTPD.

## Accelerator modes

| Mode | `n_gpu_layers` | Meaning |
|---|---|---|
| CPU | `0` | Every layer on the CPU |
| GPU | all layers | Every layer on the Vulkan GPU backend |
| CPU + GPU | half the layers | Layers split evenly |

The layer count is read from the GGUF header before loading. Changing the mode reloads the model. GPU modes need the GPU APK and a working Vulkan driver; if the GPU load fails, LocalMind falls back to CPU and tells you.

## Install

1. Open the [latest release](https://github.com/officialprincekr/Better-ai-gallery-/releases/latest).
2. Download `LocalMind-v2.1.0-cpu.apk` (recommended — runs everywhere) or `LocalMind-v2.1.0-gpu.apk` (arm64 phones with a working Vulkan driver).
3. Optionally verify the download: `sha256sum -c SHA256SUMS.txt`.
4. Install the `.apk`, allowing installs from your browser/files app if Android asks.

Notes:

- If you previously installed a CI artifact (`localmind-cpu-apk`) or an old GGUF Lite build, uninstall it first — different signing keys cannot update each other in place.
- Releases are signed with a stable key once the `KEYSTORE_BASE64` secret is configured (see [Releasing](#releasing)); until then they carry a note in the release text.

CI builds are also available per commit: open the latest green [Android CI](https://github.com/officialprincekr/Better-ai-gallery-/actions/workflows/android-ci.yml) run and download `localmind-cpu-apk` or `localmind-gpu-apk` under **Artifacts**.

## Use

1. Tap **Choose GGUF** and pick a `.gguf` from internal storage.
2. Pick an accelerator.
3. Type a message — or tap the **microphone** button, speak, then tap it again to stop and review the text.
4. After a reply arrives, tap the **listen** button to hear it read aloud; tap again to stop.
5. The stop button interrupts generation; the model stays loaded.

Start small: Qwen2.5 1.5B, Gemma 2 2B or Llama 3.2 1B in `Q4_K_M`. The file should fit in free RAM with about 1 GB to spare.

## Build locally

```bash
bash scripts/fetch_llama_cpp.sh
bash scripts/fetch_web_assets.sh
gradle :app:assembleDebug -PenableVulkan=false
```

Requires JDK 17, Android SDK 35, NDK 27.2.12479018, CMake 3.22.1. GPU build: add `-PenableVulkan=true -Pabis=arm64-v8a` plus `-PvulkanGlslc=… -PvulkanIncludeDir=…` (see `.github/workflows/android-ci.yml`).

To build a signed release locally, pass `-PkeystoreFile=… -PkeystorePassword=… -PkeyAlias=… -PkeyPassword=…` (or set the matching `KEYSTORE_*` env vars) and run `:app:assembleRelease`. Without a keystore, release builds fall back to the debug key.

## Releasing

Maintainers publish a release by tagging — CI does the rest:

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add a matching `## X.Y.Z` section to [CHANGELOG.md](CHANGELOG.md).
3. `git tag vX.Y.Z && git push origin vX.Y.Z`

The [Release workflow](.github/workflows/release.yml) verifies the tag matches `versionName`, builds the CPU and GPU release APKs, verifies their contents with `scripts/verify_apk.sh`, writes `SHA256SUMS.txt`, and publishes a GitHub Release with the changelog section as notes. It can also be run manually from the Actions tab.

Stable signing is configured once via the **Generate Signing Keystore** workflow plus these repo secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEYSTORE_ALIAS`, `KEY_PASSWORD`. Never commit a keystore or a signing password.

## Layout

```
app/src/main/cpp/        JNI bridge to llama.cpp
app/src/main/java/com/localmind/app/
  engine/                LlamaEngine, ModelStore
  ui/                    MainActivity (chat, voice input, read-aloud)
  api/                   LocalMindApiServer (experimental, port 8080)
  skills/                Skill system groundwork (experimental)
app/src/main/assets/     Offline KaTeX chat renderer (chat.html)
app/src/androidTest/     On-device engine test
scripts/                 Dependency fetchers and APK verification
.github/workflows/       CI, branch APKs, keystore generation, releases
```

## Verification in CI

1. The native library compiles for `arm64-v8a` and `x86_64`.
2. Release APKs are checked by `scripts/verify_apk.sh`: native library, `chat.html`, KaTeX (including fonts), marked and DOMPurify must be packaged, equations must render locally, and no unpackaged `libc++_shared.so` dependency may exist.
3. The tag-to-version consistency check fails the release workflow if the git tag and `versionName` disagree.

An on-device engine smoke test exists under `app/src/androidTest/`; running it is documented in [CONTRIBUTING.md](CONTRIBUTING.md).

## Licence

MIT, see [LICENSE](LICENSE). llama.cpp and KaTeX are MIT. Models carry their own licences.
