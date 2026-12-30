# Negarit AI — ነጋሪት ድምፅ ረዳት

**Negarit AI** (*The Herald*) is a 100% offline-first, bilingual **Amharic (Ge'ez) & English** voice-controlled Android assistant built with **Kotlin**, **Jetpack Compose**, and **Material 3**.

> **100% ኔትወርክ ሳይኖር የሚሰራ | Works 100% Offline** — Voice recognition, command parsing, safety confirmations, notes, and command history run entirely on-device with zero mandatory cloud dependency.

---

## Features & Screens

1. **Onboarding & Permissions (`Route.ONBOARDING`)**
   - Bilingual branding header and 100% Offline privacy promise.
   - Interactive runtime permission cards for **Microphone (`RECORD_AUDIO`)** and **Draw Over Other Apps (`SYSTEM_ALERT_WINDOW`)**.
   - Play Store-compliant **Accessibility Mode** selector (`Standard Intents (Safe)` vs. `Advanced Screen Control` with Restricted Settings guidance).
   - `ጀምር / Get Started` stays gated until Microphone permission is granted.
2. **Voice Hub (`Route.DASHBOARD`)**
   - Sticky header, active language/model status strip, and Floating Overlay preview bubble toggle.
   - Pulsating voice orb with animated waveform bars and live transcript box.
   - **5-second safety confirmation card** with countdown bar and explicit `ሰርዝ / CANCEL` and `አረጋግጥ / CONFIRM` actions.
   - Six quick intent tiles: Call Contact, Send SMS, Open Telebirr (Safety Gate), Set Alarm (Ethiopian local time mapping), Flashlight, and Take Note.
3. **Offline Model Manager (`Route.MODEL_MANAGER`)**
   - Device storage footprint bar (`35 MB / 275 MB`).
   - ASR pack cards: **Amharic TinyASR INT4 (35 MB)** ready with interactive self-test, plus Afaan Oromo and Tigrigna (*Coming Soon*).
   - **Gemma 3 270M Compact SLM** resumable downloader with pause/resume, Wi-Fi-only toggle, and SHA-256 verification badge.
   - Local JSON Intent Playground for testing Amharic/English parsing offline.
4. **Command History (`Route.COMMAND_HISTORY`)**
   - Room-backed offline log with bilingual search, status filter chips (`All`, `Executed`, `Pending`, `Aborted`), inline transcript editor, and one-tap retry.
5. **Settings & Localization (`Route.SETTINGS`)**
   - Language selector (`አማርኛ`, `English`, `Afaan Oromo`, `ትግርኛ`).
   - VAD sensitivity slider (`-50 dB` to `-10 dB`) and offline TTS voice confirmation toggle.
   - **Always Ask Before Calling/Sending** and **Block Banking Apps from Voice Control** safety toggles.
   - Local history wipe and Engine Diagnostics readout.

---

## Architecture Summary

| Layer | Component | Responsibility |
| --- | --- | --- |
| **UI & Design System** | `ui/theme/*`, `ui/screens/*`, `ui/components/*` | High-contrast dark Material 3 palette (`#131313` surface, `#0F5132` Ethiopian forest green, `#95D4AC` primary, `#F0BD8B` ochre gold) with 1 px tonal borders, `>= 48.dp` touch targets, and bundled **Red Hat Text**, **Radio Canada Big**, **Source Code Pro**, and **Noto Sans Ethiopic** fonts (`res/font/`). |
| **Persistence** | `NegaritDatabase` (Room) + `NegaritPreferencesRepository` (DataStore) | Local SQLite storage for `voice_commands` and `local_notes`; DataStore preferences for language, VAD threshold, safety gates, and Wi-Fi-only downloads. |
| **Resumable Model Downloader** | `engine/ResumableModelDownloader.kt` | OkHttp downloader storing partial packs in `context.filesDir/models/<id>.part`, probing HTTP `Range` (`206 Partial Content` with graceful `200 OK` fallback), validating SHA-256 digests, and atomically renaming `.part` → `.bin`. |
| **Hybrid Intent Planner** | `engine/DeterministicPlanner.kt` | **Tier 1** zero-latency Amharic/English deterministic parser (`DialIntent`, `SmsDraftIntent`, `LaunchAppIntent`, `AlarmIntent`, `TorchToggle`, `SaveNote`) + `SlmPlanner` interface with `LocalRuleSlmPlanner` fallback ready to swap to **LiteRT-LM (Gemma 3 270M)** in Android Studio. |
| **Audio, ASR & Services** | `engine/AudioAndAsr.kt`, `service/NegaritServices.kt` | `AudioCaptureManager` (`AudioRecord`, 16 kHz mono 16-bit PCM + RMS dB VAD metering), `AsrEngine` interface (`SimulatedTinyAsrEngine` fallback for preview/testing), `NegaritVoiceService` (`foregroundServiceType="microphone"` with notification Stop kill-switch), and `NegaritOverlayService` shell guarded by `Settings.canDrawOverlays`. |
| **Fail-Closed Safety Policy** | `SafetyPolicy` (`model/NegaritModels.kt`) | Hard-gates sensitive Ethiopian banking/payment and USSD packages (`cn.tydic.ethiopay`, CBE Mobile Banking, CBE Birr, Amole, Awash Birr, BoA, M-Pesa Ethiopia, `com.android.phone`). Requires explicit physical tap confirmation and blocks launch while the banking safety toggle is active. |

---

## CI/CD & GitHub Releases

This repository includes two GitHub Actions workflows under `.github/workflows/` (full reference in [`docs/ci-cd.md`](docs/ci-cd.md)):

### CI Artifacts vs. Versioned Releases

| Aspect | `ci-checks.yml` (CI Checks & Build) | `release.yml` (Versioned Release Pipeline) |
| --- | --- | --- |
| **Triggers** | Pull requests & pushes to `main` (ignores `docs/**`, `README.md`, `**/*.md`), manual dispatch | SemVer tag pushes (`v*.*.*`) and manual `workflow_dispatch` |
| **Stage 1 (~10s)** | `fast-checks` (secrets, keystores, template hygiene, native `.so` detection); PRs run `pr-checks` in parallel | `preflight` (fail-fast signing check, SemVer validation, `versionCode`, release title, secret/hygiene scan) |
| **Stage 2 (Single Gradle Pass)** | `build-and-publish` (`main` / manual): runs tests, lint, debug APK, optional signed release APK/AAB, 16 KB audit, `SHA256SUMS.txt`, and updates the rolling **`latest`** GitHub Release (`Negarit AI v<ver>-dev.<run> · <date> (<sha>)`) from the **same VM** | `build-and-release`: stamps `versionCode`/`versionName`, runs tests, lint, debug APK, release APK/AAB, 16 KB audit, `SHA256SUMS.txt`, categorized changelog (`Features`, `Fixes`, `CI & Docs`, `Other`), and publishes the versioned **GitHub Release** (`Negarit AI vX.Y.Z — <headline> (Build <code>)` or `[Stable/Alpha/Beta/RC]`) |
| **Missing Signing Secrets** | Skips release signing gracefully; debug APK still builds and publishes to `latest` | **Fails hard** on tag pushes (never fakes a signed release). Manual test runs may explicitly opt into `allow_unsigned: true`, publishing clearly labeled `-unsigned` artifacts |
| **Permissions** | `contents: read` (scan/PR), `contents: write` (`build-and-publish` only) | `contents: read` (preflight), `contents: write` (`build-and-release` only) |

Both workflows use the runner's **preinstalled Android SDK** (`ANDROID_HOME`) with `yes | sdkmanager --licenses || true`, `--build-cache --configuration-cache`, and `actions/setup-java@v5` (Temurin JDK 21) so builds run reliably on `ubuntu-26.04` without legacy `tools` package or `cmdline-tools` downgrade issues.

### Creating a Versioned Release

**Option A — Push a SemVer Git Tag:**
```bash
git tag -a v0.1.0 -m "Release v0.1.0"
git push origin v0.1.0
```
Pre-release tags containing `-alpha`, `-beta`, or `-rc` (e.g., `v0.1.0-beta.1`, `v0.2.0-rc.1`) are automatically marked as **Pre-release** on GitHub and labeled `[Alpha]`, `[Beta]`, or `[RC]`.

**Option B — Manual Dispatch:**
Open **Actions → Versioned Release Pipeline → Run workflow** and configure:
- `version_tag` (e.g. `v0.1.0` or `v0.1.0-beta.1`)
- `release_title` (optional short headline, e.g. `Bilingual UI & Model Manager`)
- `prerelease` (`true`/`false`)
- `draft` (`true`/`false`)
- `allow_unsigned` (`true` only for manual test runs without signing secrets)

Each release attaches:
- `negarit-ai-<version>-debug.apk`
- `negarit-ai-<version>-release.apk` (or `-release-unsigned.apk` when `allow_unsigned=true`)
- `negarit-ai-<version>-release.aab` (or `-release-unsigned.aab` when `allow_unsigned=true`)
- `SHA256SUMS.txt`

Verify downloaded artifacts locally:
```bash
sha256sum -c SHA256SUMS.txt
```

### Required GitHub Actions Secrets

Configure under **Settings → Secrets and variables → Actions → Repository secrets**:

| Secret Name | Description |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded upload keystore (`base64 -w 0 upload-key.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | Password for the keystore file |
| `ANDROID_KEYALIAS` *(also accepts `ANDROID_KEY_ALIAS`)* | Signing key alias inside the keystore |
| `ANDROID_KEY_PASSWORD` | Password for the signing key alias |

> Never commit `.jks`, `.keystore`, `.env`, or `local.properties` files. Workflows decode the keystore exclusively into `${RUNNER_TEMP}` and remove it in an `if: always()` step.

---

## Building Locally

```bash
# Run unit tests and Android Lint
./gradlew testDebugUnitTest lintDebug

# Build debug APK
./gradlew assembleDebug

# Audit native 64-bit .so libraries and APK/AAB entries for 16 KB page alignment
python3 .github/scripts/check_16kb_alignment.py app/build/outputs/apk/debug/app-debug.apk
```

---

## Known Boundaries & Production Checklist

- **AI Studio Export → Android Studio (Native Binaries & 16 KB Alignment):** This repo ships with clean Kotlin interfaces (`AsrEngine`, `SlmPlanner`) and simulated preview fallbacks so it builds cleanly without native toolchains in browser/cloud previews. When packaging native TinyASR or LiteRT-LM `.so` libraries in Android Studio, ensure every `arm64-v8a` and `x86_64` shared object is compiled with 16 KB ELF alignment (`-Wl,-z,max-page-size=16384`). Run `.github/scripts/check_16kb_alignment.py` (enforced automatically in CI) to verify both ELF `PT_LOAD` alignment and uncompressed APK ZIP offsets.
- **Google Play `AccessibilityService` Policy:** The default mode (`Standard Intents (Safe)`) uses standard Android intents (`ACTION_DIAL`, `ACTION_SENDTO`, `ACTION_SET_ALARM`, `CameraManager.setTorchMode`) without Accessibility privileges. Any future cross-app automation using `AccessibilityService` requires Play policy justification and manual *Allow restricted settings* guidance on Android 13+.
- **ASR / SLM Model Licensing:** Verify the exact redistribution license, attribution notices, and SHA-256 hashes of any Amharic TinyASR, Afaan Oromo/Tigrigna Zipformer, or Gemma 3 270M `.tflite` model weights before hosting them on a production CDN.
