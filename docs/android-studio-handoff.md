# Negarit AI — Android Studio Native Integration Handoff

This document lists the exact drop-in contracts and Gradle steps to replace the current simulated speech/SLM backends in Android Studio with real on-device inference while preserving all UI screens, Room migrations (`v1 → v2`), safety gates, and `filesDir` model management.

---

## 1. Speech Recognition (`SpeechEngine` → `sherpa-onnx` / `TinyASR`)

- **Existing contract:** `app/src/main/java/com/example/engine/AudioAndAsr.kt`
  - `interface SpeechEngine` (`AsrEngine : SpeechEngine`)
  - Methods: `transcribeStream(pcmFlow: Flow<ShortArray>?, sampleIndex: Int): Flow<AsrPartialResult>`, `suspend fun runSelfTest(): AsrPartialResult`, `fun release()`
- **Real audio producer (already implemented):** `PcmAudioRecorder` (`AudioRecord`, 16 kHz mono 16-bit PCM, bounded 5s `PcmRingBuffer`, `Mutex`-guarded start/stop/release).
- **Recommended library:** `com.k2fsa.sherpa.onnx` (or custom CMake/NDK `tinyasr` JNI wrapper compiled with 16 KB ELF page alignment `-Wl,-z,max-page-size=16384`).
- **Wiring steps in `AppContainer` (`NegaritApplication.kt`):**
  1. Ensure the downloaded model file passes `ModelManifestValidator.validate(...)` and lives at `container.downloader.finalFile("amharic_tiny_asr_int4").absolutePath`.
  2. Implement `class SherpaOnnxSpeechEngine(modelPath: String) : SpeechEngine` setting `override val isNativeLoaded = true` and `override val loadedModelPath = modelPath`, emitting `AsrPartialResult(..., isSimulated = false)`.
  3. Swap `val asrEngine: AsrEngine = SimulatedTinyAsrEngine()` with your validated native implementation when the model pack is `DownloadState.Ready` and `!isSimulated`.
  4. Feed `PcmAudioRecorder` frames into the streaming recognizer while `NegaritVoiceService` is running (already configured with `foregroundServiceType="microphone"`).

---

## 2. Tier 2 Local SLM (`LiteRtPlanner` → `LiteRT-LM`)

- **Existing contract:** `app/src/main/java/com/example/engine/DeterministicPlanner.kt`
  - `interface LiteRtPlanner` (`SlmPlanner : LiteRtPlanner`)
  - Methods: `suspend fun plan(transcript: String): ActionPlan`, `fun close()`
- **Dependency to add in `gradle/libs.versions.toml` + `app/build.gradle.kts`:**
  ```toml
  [versions]
  litertlm = "0.0.0-alpha01" # Pin the latest stable release from Google Maven in Android Studio

  [libraries]
  google-ai-edge-litertlm = { group = "com.google.ai.edge.litertlm", name = "litertlm-android", version.ref = "litertlm" }
  ```
  ```kotlin
  // app/build.gradle.kts
  dependencies {
      implementation(libs.google.ai.edge.litertlm)
  }
  ```
- **Model files managed by `ResumableModelDownloader`:**
  - `gemma_3_270m_compact` (`.tflite` / `.task`, ~240 MB)
  - `gemma_3_1b_it_litert` (INT4 `.task`, ~530 MB, recommended 6+ GB RAM)
- **Wiring steps:**
  1. Always run Tier 1 `DeterministicPlanner.parseOrNull(transcript)` first (<15 ms, zero RAM overhead) and always keep `SafetyPolicy` checks fail-closed before executing any SLM-generated `ActionPlan`.
  2. Implement `class GemmaLiteRtPlanner(modelPath: String) : LiteRtPlanner` setting `isNativeLoaded = true`. Prompt Gemma to return compact JSON matching `ActionPlan.toJsonString()`.
  3. Validate parsed JSON fields strictly against allowed packages and `SafetyPolicy.isSensitivePackage` / `isSensitiveTranscript`.
  4. Release the native engine in `NegaritApplication.onTerminate()` / model deletion hook via `slmPlanner.close()`.

---

## 3. Model Downloads & Background Scheduling

- **Existing implementation:** `app/src/main/java/com/example/engine/ResumableModelDownloader.kt`
  - `ModelManifestValidator`: checks file existence, exact/non-empty size, and SHA-256 hex before marking any model `Ready`.
  - `NetworkConstraintGuard`: enforces `ConnectivityManager` unmetered/Wi-Fi checks and a 100 MB storage safety reserve via `StatFs`.
  - OkHttp `Range: bytes=<offset>-` resume (`206` / `200` fallback), `Retry-After` parsing on HTTP `429`/`503`, and clean `416` validation/recovery.
  - `ModelDownloadJobScheduler`: zero-dependency platform `JobInfo` helper (`NETWORK_TYPE_UNMETERED`, `setRequiresStorageNotLow(true)`).
- **Optional WorkManager migration in Android Studio:**
  - Add `androidx.work:work-runtime-ktx` to `gradle/libs.versions.toml` and `app/build.gradle.kts` if you want guaranteed OS-persisted retries across app restarts and reboots.
  - Wrap `container.downloader.download(...)` inside a `CoroutineWorker` with `NetworkType.UNMETERED` (when `wifiOnlyDownload == true`) and `setRequiresStorageNotLow(true)`.
  - Replace placeholder `https://models.negarit.local/...` catalog URLs and pin real 64-character SHA-256 checksums before production release.

---

## 4. Safety, Restricted Settings & Hardware Verification Checklist

- Keep `ACTION_DIAL` as the default for calls; `ACTION_CALL` is only used when the user enables **Direct Call** in Settings and grants `CALL_PHONE`.
- Verify **Block Banking Apps** fails closed for `cn.tydic.ethiopay`, CBE, Dashen/Amole, Awash, M-Pesa, USSD codes (`*804#`, `*123*45#`), and password/PIN/OTP keywords.
- Confirm every native `.so` bundled by `sherpa-onnx` or `litertlm-android` passes the existing CI 16 KB page-alignment check (`.github/scripts/check_16kb_alignment.py`).
- Test sideload APK onboarding on Android 13–16 devices using the **Restricted Settings Helper Card** (`Settings → Apps → Negarit AI → ⋮ → Allow restricted settings`) only when opting into **Advanced Screen Control**.
- Replace `Simulated` labels on `SettingsScreen` Diagnostics with live JNI memory/latency stats once native engines report real metrics.
