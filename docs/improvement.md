# Negarit AI — Project Analysis & Improvement Roadmap

A refreshed, codebase-grounded audit of **Negarit AI (`ነጋሪት ድምፅ ረዳት`)** updated against the current repository implementation. It records what has been completed since the previous audit, tracks remaining runtime/security/AI gaps, flags newly emerged maintainability hotspots, and orders next steps into practical execution waves. Every item references the exact file or symbol observed on disk.

**Current Snapshot**
- **Source Footprint:** Modularized under Wave 2–4 with **6 focused test suites** (`DeterministicPlannerTest`, `ResumableModelDownloaderTest`, `NegaritDatabaseTest`, `NegaritViewModelTest`, `NegaritCoreUnitTest`, `Wave34IntegrationTest`), 3 GitHub Actions workflows (`pr-checks.yml`, `ci-checks.yml`, `release.yml`), and 1 Python 16 KB ELF alignment audit script.
- **Build & Test Status:** Compiles cleanly with Kotlin/Compose/AGP 9.1.1 (`applicationId = com.aistudio.negaritai.kxmpzq`, `namespace = com.example`, `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`, Gradle 9.3.1, Temurin JDK 21). Release R8 minification/resource shrinking enabled with explicit keep rules (`proguard-rules.pro`). `./gradlew :app:testDebugUnitTest` passes (**46 tests**).
- **Core Architecture:** `AppContainer` manual DI (`NegaritApplication`), `AsrController` (3-backend STT with live `Flow<ShortArray>` PCM/VAD gating), `TtsFeedbackManager` (state-driven Android TTS), `ResumableModelDownloader` + `ModelDownloadWorker` (`WorkManager` HTTP `Range` `206`/`200` + SHA-256 + optional Ed25519 + atomic rename), `LiteRtPlanSchemaValidator`, `ContactLookupRepository` (optional `READ_CONTACTS` fuzzy matching + disambiguation sheet), `NegaritOverlayService` (`WindowManager` bubble with drag-to-dismiss), `BankingSafetyAuthHelper` (`BiometricPrompt`), `FeatureGateCalculator`, Room v2 (`MIGRATION_1_2`) + DataStore persistence, and Material 3 dark theme with Noto Sans Ethiopic typography.

**Priority Legend**
- **P0 — Critical / Production Blocker:** Must fix before shipping to real users or Google Play.
- **P1 — High Impact:** Core functionality, security, reliability, or testing improvements.
- **P2 — Medium / Quality & Maintainability:** Architecture, localization, accessibility, and developer experience.
- **P3 — Future / Nice to Have:** Platform expansion, adaptive layouts, and long-term polish.

---

## 0. Completed Since Previous Audit

| Previous Item | Status | Current Implementation (Observed) |
| --- | --- | --- |
| **Downloader disconnected from ViewModel** | ✅ **Done** | `NegaritViewModel` now calls `ResumableModelDownloader.download(...)` in Live mode (with an explicit `Simulated Demo Mode` toggle). Every downloadable model (`amharic_tiny_asr_int4`, `gemma_3_270m_compact`, `gemma_3_1b_it_litert`) has an independent state machine (`Idle`, `Downloading` with MB/s + ETA, `Paused` preserving `.part`, `Verifying` SHA-256 spinner, `Ready` with `Test`/`Re-verify`/`Delete`, and `Failed` with `Retry`/`Cancel`). `Cancel` aborts the active OkHttp `Call`, deletes `.part`, and resets to `Idle`. |
| **Hardcoded device storage** | ✅ **Done** | `ModelManagerScreen.kt` uses real `StatFs(context.filesDir.absolutePath)` via `ResumableModelDownloader` and `computeDirectoryFootprintBytes()`. |
| **Saved notes had no viewer UI** | ✅ **Done** | `CommandHistoryScreen.kt` now includes a `Commands` / `Notes` tab with full add, edit, delete, copy, and share CRUD backed by `LocalNoteDao` (plus Room `MIGRATION_1_2` adding `auditSource`). |
| **TTS lifecycle & locale detection** | ✅ **Done** | `TtsFeedbackManager.kt` replaced the inline `TextToSpeech` inside `ActionExecutor`. It checks `isLanguageAvailable()` for `am-ET`/`en-US`/`om-ET`/`ti-ET`, manages `AudioFocus` (`USAGE_ASSISTANCE_ACCESSIBILITY`) and `UtteranceProgressListener`, supports optional English fallback, surfaces live status in Settings (`Ready`, `No voice installed`, `TTS unavailable`, `Disabled`), and adds a one-tap `Install Voice Pack` action. |
| **Real STT fallback & source honesty** | ✅ **Done** | `AsrController.kt` coordinates three explicit backends with honest UI badges (`TinyASR • Local`, `System STT`, and `Simulated`): native `AsrEngine` when verified, Android `SpeechRecognizer` (`callbackFlow` on main looper) in Live mode without `.so` libs yet, and `SimulatedTinyAsrEngine` strictly gated to Demo Mode. |
| **Reactive cross-app feature gates** | ✅ **Done** | `FeatureGateState.kt` (`FeatureGateCalculator.compute(...)`) drives Voice Hub mic gating, `RECORD_AUDIO` prompt CTA, `SYSTEM_ALERT_WINDOW` overlay gating, coming-soon language warnings (`om`/`ti`), Tier 2 SLM locking (`Local Intent Playground` badge + scroll-to-Gemma jump), TTS status, and fail-closed banking safety. `MainActivity` refreshes runtime permissions on `Lifecycle.Event.ON_RESUME`. |
| **Ethiopian time disambiguation** | ✅ **Partial → Improved** | `EthiopianTimeConverter` and `DeterministicPlanner.extractAlarmTime()` now handle `am`/`pm`/`lt`, Ge'ez colon `፡`, and time-of-day cues (`ማታ`, `ምሽት`, `ከሰዓት`, `evening`, `night`). Ethiopic numerals (`፩`–`፺`) remain open (see §2). |
| **Fail-closed safety expansion** | ✅ **Improved** | `SafetyPolicy` (`NegaritModels.kt`) now enforces `USSD_PATTERN` regex, secret keywords (`password`, `pin`, `otp`, `cvv`, `የይለፍ ቃል`, `ፒን`, `ኮድ`), expanded Ethiopian banking package blocklist (`Telebirr`, `CBE`, `CBE Birr`, `Amole/Dashen`, `Awash Birr`, `BOA`, `M-Pesa`, `com.android.phone`), and `canProceedWithManualLaunch(...)`. URI-level dialer sanitization remains open (see §3). |
| **HTTPS check in downloader** | ✅ **Partial** | `ResumableModelDownloader.download()` rejects non-`https://` URLs at runtime (`line 331`). A manifest-level `network_security_config.xml` is still missing (see §3). |
| **Near-zero unit test coverage** | ✅ **Improved** | `NegaritCoreUnitTest.kt` (379 lines, **12 real JVM tests**) covers bilingual Tier 1 intents, Ge'ez normalization, `SafetyPolicy`, `EthiopianTimeConverter`, `ModelManifestValidator` SHA-256 verification, `Retry-After` parsing, `PcmRingBuffer`, and all 6 `FeatureGateCalculator` gates. |
| **16 KB alignment & SHA-256 CI steps** | ✅ **Done** | `.github/scripts/check_16kb_alignment.py` and `SHA256SUMS.txt` generation are wired into `ci-checks.yml` and `release.yml`, alongside `pr-checks.yml`. |
| **Wave 1 — Onboarding start route** | ✅ **Done** | `NegaritViewModel.onboardingCompleteResolved` gates `MainActivity`'s `NavHost` behind the first DataStore emission (with a lightweight dark loading state) so returning users land directly on `Route.DASHBOARD`. |
| **Wave 1 — Duplicate bottom-nav lambda** | ✅ **Done** | `NegaritBottomNavBar` in `MainActivity.kt` reuses `navigateToTab` directly. |
| **Wave 1 — TTS idle lifecycle release** | ✅ **Done** | `NegaritApplication` registers `ActivityLifecycleCallbacks` + `onTrimMemory` to call `TtsFeedbackManager.releaseIfIdle()` when backgrounded (with lazy re-init on demand), keeping `shutdown()` safe for tests. |
| **Wave 1 — USSD/MMI `tel:` & `smsto:` sanitization** | ✅ **Done** | `ActionExecutor.sanitizeDialNumber(...)` rejects `*`, `#`, `%23`, `%2A`, `;`, `,`, `/`, `?`, `@`, and malformed numbers fail-closed before firing `ACTION_DIAL`, `ACTION_CALL`, or `ACTION_SENDTO`. |
| **Wave 1 — Network security & extraction rules** | ✅ **Done** | Added `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`) referenced in `AndroidManifest.xml`, and replaced TODO comments in `res/xml/data_extraction_rules.xml` with explicit deny-all `<cloud-backup>` and `<device-transfer>` rules. |
| **Wave 1 — Room schema export** | ✅ **Done** | `NegaritDatabase` sets `exportSchema = true` with KSP `room.schemaLocation` exporting schemas under `app/schemas/`. |
| **Wave 1 — CI/CD 4-secret signing & signature verify** | ✅ **Done** | `ci-checks.yml` and `release.yml` validate and pass all 4 secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) into Gradle and verify signed release artifacts with `apksigner verify --print-certs` and `jarsigner -verify` before publishing. |
| **Wave 2 — ViewModel & downloader modularization** | ✅ **Done** | `NegaritViewModel.kt` slimmed to **193 lines** coordinating `SettingsViewModel.kt` (107), `HistoryViewModel.kt` (159), `ModelManagerViewModel.kt` (548), and `VoiceHubViewModel.kt` (558). `ResumableModelDownloader.kt` split from 684 to **553 lines** by extracting `NegaritModelCatalog.kt` (80) and `ModelManifestValidator.kt` (97). |
| **Wave 2 — Screen UI extraction & `DateUtils` timestamps** | ✅ **Done** | Extracted `VoiceOrbSection.kt`, `VoiceGateBanner.kt`, `ConfirmationCard.kt`, `QuickIntentGrid.kt`, `DraggableOverlayBubble.kt` (`VoiceHubScreen.kt`: 460 lines); `ModelPackCard.kt`, `StorageOverviewCard.kt`, `IntentPlaygroundCard.kt`, `CustomUrlDialog.kt` (`ModelManagerScreen.kt`: 353 lines); `CommandHistoryList.kt`, `OfflineNotesSection.kt` (`CommandHistoryScreen.kt`: 263 lines, switched from `SimpleDateFormat` to `DateUtils.getRelativeTimeSpanString`); `TtsStatusCard.kt`, `EngineDiagnosticsCard.kt` (`SettingsScreen.kt`: 476 lines); `PermissionActionCard.kt`, `AccessibilityModeSelector.kt` (`OnboardingScreen.kt`: 321 lines). |
| **Wave 2 — Ge'ez homophones & Ethiopic numerals** | ✅ **Done** | `DeterministicPlanner.kt` now includes `foldGeezHomophones(...)` (`ሐ/ኀ→ሀ`, `ሠ→ሰ`, `ዐ→አ`, `ፀ→ጸ`) and `convertEthiopicNumerals(...)` (`፩`–`፺፱`) for alarm times, contact matching, and resilient ASR intent parsing. |
| **Wave 2 — Real test suites replacing starter placeholders** | ✅ **Done** | Replaced `ExampleUnitTest.kt` and `ExampleRobolectricTest.kt` with `ResumableModelDownloaderTest.kt` (`MockWebServer`), `NegaritDatabaseTest.kt` (Room `MIGRATION_1_2` + CRUD), `NegaritViewModelTest.kt` (gates, 5 s timeout, banking auto-block, Tier 2 SLM lock, cancel cleanup), and `DeterministicPlannerTest.kt` (homophones, Ethiopic numerals, code-switching, noisy inputs). |
| **Wave 3 — Live PCM/VAD pipeline & Ed25519/schema checks** | ✅ **Done** | `PcmAudioRecorder.pcmFrameFlow(...)` emits RMS/VAD-gated `ShortArray` frames using `preferences.vadSensitivityDb` (`VadEnergyGate` with hangover) into `AsrController.transcribe(...)` and binds live dB feedback + `VAD Open` readout onto `VoiceOrbSection`. Added `ModelManifestValidator.verifyEd25519Signature(...)`, HTTPS-only `BuildConfig.MODEL_CATALOG_BASE_URL` catalog hook (`NegaritModelCatalog.resolveDownloadUrl`), and strict `LiteRtPlanSchemaValidator.parseAndValidate(...)`. |
| **Wave 3 — Optional `READ_CONTACTS` fuzzy matching** | ✅ **Done** | Added `ContactLookupRepository` + `ContactFuzzyMatcher` (Ge'ez homophone folding, Amharic↔Latin phonetic aliases, Levenshtein scoring, USSD sanitization) and Material 3 `ContactDisambiguationSheet` wired into `VoiceHubViewModel` and `VoiceHubScreen` (`btn_grant_contacts`). |
| **Wave 3–4 — `WorkManager` downloads & real services** | ✅ **Done** | Migrated large Live model downloads to `ModelDownloadWorker` (`CoroutineWorker` with `dataSync` foreground notification and `UNMETERED`/`CONNECTED` + storage constraints). Upgraded `NegaritOverlayService` to a real `WindowManager` draggable bubble with edge-snapping and drag-to-dismiss kill zone, and wired `NegaritVoiceService` toggle with `POST_NOTIFICATIONS` on Android 13+. |
| **Wave 4 — Biometric banking guard, R8 & accessibility** | ✅ **Done** | Disabling `Block Banking Apps from Voice Control` now requires an explicit warning dialog + `BankingSafetyAuthHelper` (`BiometricPrompt` / device credential fail-closed). Enabled `isMinifyEnabled = true` and `isShrinkResources = true` on `release` with explicit `proguard-rules.pro` and R8 `mapping.txt` artifact upload in `ci-checks.yml` / `release.yml`. Added TalkBack `LiveRegionMode` semantics (`Assertive` on safety/hard-lock, `Polite` on transcript/banner) and verified Ge'ez typography at `fontScale = 1.5f` (with `QuickIntentGrid`, `ConfirmationCard`, and `StatusPill` multi-line wrapping). |

---

## 1. Remaining Bugs & Functional Gaps (Fix First)

| Priority | Area | Current State (Observed) | Recommended Improvement |
| --- | --- | --- | --- |
| **P0** | **Onboarding start route** (`MainActivity.kt`) | ✅ **Done (Wave 1)** — `NavHost` waits for `NegaritViewModel.onboardingCompleteResolved` with a lightweight loading screen and lands returning users directly on `Route.DASHBOARD`. | — |
| **P0** | **Placeholder CDN URLs & dummy hashes** (`NegaritModelCatalog.kt`) | `BuildConfig.MODEL_CATALOG_BASE_URL` HTTPS override (`NEGARIT_MODEL_BASE_URL`) and Ed25519 signature verification are wired, but no external production CDN artifacts or real SHA-256/Ed25519 pins are hosted yet (`hasConfiguredLiveBaseUrl()` is `false` by default). | Host real HTTPS model artifacts on a CDN, supply `NEGARIT_MODEL_BASE_URL` in release CI, and pin real SHA-256 + Ed25519 public key/signatures before production launch. |
| **P1** | **PCM audio not piped into native ASR** (`AudioAndAsr.kt`, `AsrController.kt`) | ✅ **Done (Wave 3)** — `PcmAudioRecorder.pcmFrameFlow(...)` applies `VadEnergyGate` using `preferences.vadSensitivityDb`, feeds live `Flow<ShortArray>` into `AsrEngine.transcribeStream(...)`, and updates live dB orb rings on Voice Hub. | — |
| **P1** | **Background & Overlay services not active** (`NegaritServices.kt`, `ModelDownloadWorker.kt`) | ✅ **Done (Wave 3–4)** — `NegaritOverlayService` uses a real `WindowManager` draggable bubble with drag-to-dismiss; `NegaritVoiceService` is toggled with `POST_NOTIFICATIONS` on Android 13+; large Live downloads run through `WorkManager` (`ModelDownloadWorker`, `dataSync` foreground service). | — |
| **P1** | **Hardcoded 4-contact map** (`ContactLookupRepository.kt`) | ✅ **Done (Wave 3)** — Optional `READ_CONTACTS` fuzzy matching (`ContactFuzzyMatcher` + `ContactsContract.CommonDataKinds.Phone`) with `ContactDisambiguationSheet` handles multi-match selection; static fallback remains only when permission is not granted. | — |
| **P2** | **Duplicate bottom-nav lambda** (`MainActivity.kt`) | ✅ **Done (Wave 1)** — `NegaritBottomNavBar` now passes `onNavigate = navigateToTab`. | — |
| **P2** | **Untracked Room seed scope** (`NegaritDatabase.kt`) | `buildDatabase()` (`lines 119–141`) still uses `arrayOfNulls<NegaritDatabase>(1)` inside `onCreate` and launches an untracked `CoroutineScope(Dispatchers.IO)` to seed history and notes. | Inject an application-scoped coroutine dispatcher/scope (or explicit first-run initializer) so cold starts and tests are deterministic. |
| **P2** | **Template XML rules comment** (`app/src/main/res/xml/data_extraction_rules.xml`) | ✅ **Done (Wave 1)** — Explicit deny-all `<cloud-backup>` and `<device-transfer>` rules replace the template TODO comment. | — |
| **P2** | **TTS shutdown lifecycle** (`NegaritApplication.kt`) | ✅ **Done (Wave 1)** — `ActivityLifecycleCallbacks` + `onTrimMemory` call `TtsFeedbackManager.releaseIfIdle()` when idle and backgrounded (with lazy re-init), keeping `shutdown()` safe for tests. | — |

---

## 2. Offline AI & Amharic / Ethiopian Language Improvements

- **P0 — Real Native ASR Integration (`AsrEngine`):** Plug in an actual on-device inference runtime (e.g., **Sherpa-ONNX / Zipformer INT8** or quantized TinyASR) packaged per-ABI (`arm64-v8a` primary, `x86_64` for emulator). Right now only `SimulatedTinyAsrEngine` implements `AsrEngine`, while Live mode falls back to Android `SpeechRecognizer` (`System STT`). Verify every bundled `.so` passes **16 KB page alignment** via `.github/scripts/check_16kb_alignment.py`.
- **P0 — Real Tier 2 SLM Integration (`LiteRtPlanner` / `SlmPlanner`):** Replace `LocalRuleSlmPlanner` with **LiteRT-LM / MediaPipe LLM Inference** executing downloaded `Gemma 3 270M Compact` or `Gemma 3 1B-IT` packs with grammar-constrained JSON validated strictly against the `ActionPlan` schema before execution.
- [x] **P1 — Ge'ez Homophone Normalization (`DeterministicPlanner.kt`):** Added `foldGeezHomophones(...)` folding `ሐ`/`ኀ` → `ሀ`, `ሠ` → `ሰ`, `ዐ` → `አ`, `ፀ` → `ጸ` across all 7 orders during matching while keeping display transcripts faithful.
- [x] **P1 — Ethiopic Numerals (`DeterministicPlanner.kt`):** Added `convertEthiopicNumerals(...)` converting `፩`–`፺፱` into ASCII digits inside `parseOrNull()` and `extractAlarmTime()`.
- **P1 — Multi-Language Intent Grammars (`om` & `ti`):** `SettingsScreen` and `FeatureGateCalculator` properly gate **Afaan Oromo** and **Tigrigna** when models are absent, but `DeterministicPlanner` still parses only Amharic and English. Add dedicated rule tables and test vectors for `om` and `ti` alongside their Zipformer models.
- **P2 — Model Attribution & Signature Registry:** Expose full upstream license text, model version, and Ed25519 signature verification inside Model Manager detail sheets so a compromised mirror cannot swap binaries even with valid HTTPS.
- **P2 — Deeper Native Engine Telemetry (`SettingsScreen.kt`):** Diagnostics now show live `Active STT Source`, `Tier 2 SLM Status`, `TTS Status`, and `Banking Safety Gate`. Once JNI runtimes are linked, add live RAM (`Debug.MemoryInfo`), `Build.SUPPORTED_ABIS`, real p50/p95 inference latency, and loaded model file path.

---

## 3. Security, Privacy & Play Policy Hardening

- [x] **P0 — USSD / MMI URI Sanitization (`ActionExecutor.kt`):** `ActionExecutor.sanitizeDialNumber(...)` rejects `*`, `#`, `%23`, `%2A`, `;`, `,`, `/`, `?`, `@`, and malformed numbers fail-closed before firing `ACTION_DIAL`, `ACTION_CALL`, or `ACTION_SENDTO`.
- [x] **P0 — Re-authenticate Before Disabling Banking Safety Gate (`SettingsScreen.kt`):** Turning `Block Banking Apps from Voice Control` OFF now triggers an explicit warning `AlertDialog` followed by `BankingSafetyAuthHelper` (`BiometricPrompt` / device credential, fail-closed on cancel/error).
- [x] **P1 — Manifest Network Security Config (`AndroidManifest.xml`):** Added `res/xml/network_security_config.xml` enforcing `cleartextTrafficPermitted="false"` and referenced it in `AndroidManifest.xml`.
- [x] **P1 — Release Minification & R8 Rules (`app/build.gradle.kts`, `app/proguard-rules.pro`):** Enabled `isMinifyEnabled = true` and `isShrinkResources = true` for `release`, added explicit keep rules for Room, WorkManager, Biometric, OkHttp, models, and native JNI/Sherpa-ONNX/LiteRT-LM boundaries, and uploaded `mapping.txt` in CI/release workflows.
- **P1 — Optional Encrypted Local Storage:** Consider **SQLCipher** (or Android Keystore-wrapped encryption) for `negarit_offline.db` so private transcripts, contacts, and notes are protected at rest, and confirm exclusion from backups and device transfers.
- **P2 — Play Store `AccessibilityService` Disclosure:** Keep `Standard Intents (Safe)` as default. Before shipping any real `Advanced Screen Control` accessibility engine, add Google Play's mandatory prominent disclosure dialog and privacy rationale prior to opening system Accessibility settings.

---

## 4. Architecture, Code Quality & Maintainability

- [x] **P1 — Modularize Oversized Files (Completed in Wave 2):**
  - `NegaritViewModel.kt` (**193 lines**, down from 1,367) → split into `VoiceHubViewModel.kt` (558), `ModelManagerViewModel.kt` (548), `HistoryViewModel.kt` (159), and `SettingsViewModel.kt` (107).
  - `VoiceHubScreen.kt` (**460 lines**, down from 1,275) → extracted `VoiceOrbSection.kt` (353), `VoiceGateBanner.kt` (113), `ConfirmationCard.kt` (213), `QuickIntentGrid.kt` (148), and `DraggableOverlayBubble.kt` (175).
  - `ModelManagerScreen.kt` (**353 lines**, down from 1,110) → extracted `ModelPackCard.kt` (518), `StorageOverviewCard.kt` (90), `IntentPlaygroundCard.kt` (304), and `CustomUrlDialog.kt` (77).
  - `CommandHistoryScreen.kt` (**263 lines**, down from 860) → split into `CommandHistoryList.kt` (423) and `OfflineNotesSection.kt` (297).
  - `ResumableModelDownloader.kt` (**553 lines**, down from 684) → extracted `NegaritModelCatalog.kt` (80) and `ModelManifestValidator.kt` (97).
  - `SettingsScreen.kt` (**476 lines**, down from 641) → extracted `TtsStatusCard.kt` (106) and `EngineDiagnosticsCard.kt` (177).
  - `OnboardingScreen.kt` (**321 lines**, down from 539) → extracted `PermissionActionCard.kt` (136) and `AccessibilityModeSelector.kt` (153).
- **P1 — Type-Safe Navigation Compose:** Replace string constants in `Route` with `@Serializable` route objects after adding `kotlinx-serialization`.
- **P2 — Package & Namespace Refactor (Post-Export):** After permanently leaving the prototype workspace, refactor `namespace = "com.example"` and `package com.example.*` to match the final app domain.
- **P2 — Extract Hardcoded UI Strings for Real Localization:** Replace inline bilingual literals with `stringResource(R.string.*)` backed by `values/strings.xml`, `values-am/`, `values-om/`, and `values-ti/`, and sync `AppCompatDelegate.setApplicationLocales(...)` with the in-app language picker.
- **P2 — Clean Unused Dependencies & Template Gradle Blocks:** Remove commented-out Firebase/CameraX/Retrofit/Moshi blocks from `app/build.gradle.kts` (and `google-services` if unused) once exported permanently.
- [x] **P2 — Room Schema Export (`NegaritDatabase.kt`):** Changed `exportSchema = true` with KSP `room.schemaLocation` configured to export schemas under `app/schemas/`. Write migration tests for future versions beyond `MIGRATION_1_2`.
- [x] **P2 — Locale-Aware Timestamps (`CommandHistoryList.kt`):** Replaced `java.text.SimpleDateFormat` with `android.text.format.DateUtils.getRelativeTimeSpanString`.
- **P2 — Static Analysis & Formatting:** Add **Spotless** (`ktlint`) and **Detekt** checks to `.github/workflows/pr-checks.yml`.

---

## 5. Testing Strategy (Current Progress & Remaining Gaps)

- **Covered Test Suites (Starter Placeholders Removed):** `NegaritCoreUnitTest.kt`, `DeterministicPlannerTest.kt`, `ResumableModelDownloaderTest.kt` (`MockWebServer`), `NegaritDatabaseTest.kt` (Robolectric), and `NegaritViewModelTest.kt` (Coroutines + Robolectric).

| Priority | Test Suite | Status & Coverage |
| --- | --- | --- |
| **P1** | **`ResumableModelDownloaderTest` (MockWebServer)** | ✅ **Done** — HTTP `206 Partial Content` resume offset, `200 OK` full restart, `Pause` preserving `.part`, `Cancel` deleting `.part` while preserving verified `model.bin`, Wi-Fi-only guard, HTTPS rejection, SHA-256 mismatch failure, and atomic `.part` → `model.bin` rename with manifest. |
| **P1** | **`NegaritDatabaseTest` (Robolectric)** | ✅ **Done** — `MIGRATION_1_2`, `VoiceCommandDao` & `LocalNoteDao` CRUD, ordering, and `clearAll()`. |
| **P1** | **`NegaritViewModelTest` (Coroutines Test)** | ✅ **Done** — `FeatureGateState` transitions, 5 s safety confirmation timeout auto-abort, banking fail-closed auto-block, `SYSTEM_STT` vs `SIMULATED` routing, Tier 2 SLM locked fallback, and `cancelModelDownload` cleanup. |
| **P1** | **`DeterministicPlannerTest`** | ✅ **Done** — Ge'ez homophones, Ethiopic numerals, mixed Amharic/English code-switching, malformed colons/spacing, and empty/noisy/sensitive transcripts. |
| **P2** | **`Wave34IntegrationTest` (Robolectric + Compose)** | ✅ **Done** — `PcmAudioRecorder.computeRmsDb` + `VadEnergyGate`, real `Ed25519` signature check & tamper rejection, `NegaritModelCatalog.resolveDownloadUrl` HTTPS guard, `LiteRtPlanSchemaValidator` strict JSON & banking fail-closed, `ContactFuzzyMatcher` homophones/aliases/USSD rejection, and Ge'ez `fontScale = 1.5f` Compose rendering with TalkBack `LiveRegionMode` assertions. |
| **P2** | **Visual / Screenshot Regression** | Open — add **Paparazzi** or **Roborazzi** snapshots for dark theme, `fontScale = 1.5f`, and Ge'ez glyph metrics. |

---

## 6. Accessibility, Motion & Responsive UI

- [x] **P1 — TalkBack Live Regions:** Added `Modifier.semantics { liveRegion = LiveRegionMode.Polite / Assertive }` to the live transcript card, execution status banner, mic gate banner, and 5-second safety confirmation countdown card.
- [x] **P1 — Font Scale (`1.3x`–`2.0x`) & Ge'ez Line Height Audit:** Updated `StatusPill` (`20.sp` line height, `maxLines = 2`), `ConfirmationCard` buttons (`maxLines = 2`), and `QuickIntentGrid` Amharic subtitles (`maxLines = 2`), and verified rendering at `fontScale = 1.5f` in `Wave34IntegrationTest`.
- **P2 — Adaptive `WindowSizeClass` Layouts:** Replace the fixed `widthIn(max = 520.dp)` portrait shell on `Medium`/`Expanded` devices (tablets/foldables) with a `NavigationRail`, List-Detail split on `CommandHistoryScreen`, and side-by-side Voice Orb + Quick Intents on `VoiceHubScreen`.
- **P2 — Haptic Feedback:** Add tactile cues (`HapticFeedbackType.LongPress` / `TextHandleMove`) on orb start/stop, confirmation appearance, and banking safety blocks.
- **P2 — High-Contrast Outdoor Legibility:** Verify WCAG `>= 4.5:1` contrast across `onSurfaceVariant`, `secondary`, and `tertiary` badge pairings for bright outdoor daylight readability.

---

## 7. CI/CD & Release Pipeline Polish

- [x] **P0/P1 — Align CI Workflow Secret Names (`ci-checks.yml`, `release.yml`):** Both workflows explicitly validate and pass all 4 secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) into Gradle signing (`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`).
- [x] **P1 — Real Signature Verification Before Publishing (`ci-checks.yml`, `release.yml`):** Runs `apksigner verify --print-certs` on the signed release APK and `jarsigner -verify -verbose -certs` on the AAB before uploading/publishing, failing fast on unsigned or mis-signed outputs.
- **P1 — Extract Composite Action (`.github/actions/setup-android-env/action.yml`):** Deduplicate the JDK 21 + preinstalled Android SDK + Gradle setup block currently repeated across workflows.
- [x] **P1 — Upload R8 Mapping Files:** Enabled `isMinifyEnabled = true` on `release` and attached `app/build/outputs/mapping/release/mapping.txt` to CI reports and release artifacts (`if-no-files-found: ignore`).
- **P1 — Pin Actions & Add Dependabot:** Pin GitHub Actions to commit SHAs (rather than `@v4`/`@v5`) and add `.github/dependabot.yml` for `github-actions` and `gradle`.
- **P2 — Grouped Changelog & Repo Governance Files:** Group `release.yml` notes by Features/Fixes/Security/Maintenance, attach `16kb-audit-report.txt`, and add root `LICENSE` and `SECURITY.md` files (with responsible disclosure guidance for banking safety bypasses).

---

## Suggested Implementation Order

1. **Wave 1 (Quick Blockers & Hardening) — ✅ Completed:** Fixed `MainActivity.kt` returning-user `startDestination` and duplicate `navigateToTab` lambda; added idle TTS lifecycle release in `NegaritApplication.kt` / `TtsFeedbackManager.kt`; added `tel:` / `smsto:` URI USSD/MMI sanitization in `ActionExecutor.kt`; added `res/xml/network_security_config.xml` and deny-all `data_extraction_rules.xml`; enabled Room `exportSchema = true` under `app/schemas/`; validated all 4 signing secrets + added `apksigner`/`jarsigner` verification in `ci-checks.yml` and `release.yml`.
2. **Wave 2 (Modularity & Test Depth) — ✅ Completed:** Split `NegaritViewModel.kt`, `VoiceHubScreen.kt`, `ModelManagerScreen.kt`, `CommandHistoryScreen.kt`, `ResumableModelDownloader.kt`, `SettingsScreen.kt`, and `OnboardingScreen.kt`; switched timestamps to `DateUtils`; added Ge'ez homophone folding and Ethiopic numeral conversion; replaced starter tests with `ResumableModelDownloaderTest`, `NegaritDatabaseTest`, `NegaritViewModelTest`, and `DeterministicPlannerTest`.
3. **Wave 3 (Live Audio, Verification & Contacts) — ✅ App Code Completed (External Assets Pending):** Wired live `PcmAudioRecorder` `Flow<ShortArray>` + `VadEnergyGate` into `AsrEngine` and Voice Hub orb; added `Ed25519` manifest checks, `BuildConfig.MODEL_CATALOG_BASE_URL` HTTPS override hook, and `LiteRtPlanSchemaValidator`; added optional `READ_CONTACTS` fuzzy matching + `ContactDisambiguationSheet` and `WorkManager` background downloads. *Remaining external release ops:* host real HTTPS model artifacts + real SHA-256/Ed25519 pins, link native 16 KB-aligned Sherpa-ONNX/LiteRT-LM `.so` binaries, and add `om`/`ti` grammars.
4. **Wave 4 (Security Polish, Services & Play Readiness) — ✅ Core Completed:** Enabled R8 minification/shrinking + `mapping.txt` upload, added `BiometricPrompt` re-auth before disabling banking safety, implemented real `NegaritOverlayService` `WindowManager` bubble + `POST_NOTIFICATIONS` `NegaritVoiceService` toggle, added TalkBack live regions, and verified Ge'ez typography at `fontScale = 1.5f`. *Remaining long-term items:* extract localized `strings.xml` (`am`/`en`/`om`/`ti`), add `WindowSizeClass` tablet layouts, and add screenshot regression tests.
