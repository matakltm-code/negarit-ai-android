# Negarit AI — Project Analysis & Improvement Roadmap

A refreshed, codebase-grounded audit of **Negarit AI (`ነጋሪት ድምፅ ረዳት`)** updated against the current repository implementation. It records what has been completed since the previous audit, tracks remaining runtime/security/AI gaps, flags newly emerged maintainability hotspots, and orders next steps into practical execution waves. Every item references the exact file or symbol observed on disk.

**Current Snapshot**
- **Source Footprint:** **~11,706 total lines** across 25 Kotlin source files, 3 test files (12 substantive JVM unit tests + 2 starter tests), 3 GitHub Actions workflows (`pr-checks.yml`, `ci-checks.yml`, `release.yml`), and 1 Python 16 KB ELF alignment audit script (up from ~6,444 lines in the previous audit).
- **Build & Test Status:** Compiles cleanly with Kotlin/Compose/AGP 9.1.1 (`applicationId = com.aistudio.negaritai.kxmpzq`, `namespace = com.example`, `minSdk = 24`, `targetSdk = 37`, `compileSdk = 37`, Gradle 9.3.1, Temurin JDK 21). `./gradlew :app:testDebugUnitTest` passes.
- **Core Architecture:** `AppContainer` manual DI (`NegaritApplication`), `AsrController` (3-backend STT), `TtsFeedbackManager` (state-driven Android TTS), `ResumableModelDownloader` (OkHttp HTTP `Range` `206`/`200` + SHA-256 + atomic rename), `FeatureGateCalculator` (single reactive gate state), Room v2 (`MIGRATION_1_2`) + DataStore persistence, and Material 3 dark theme with Noto Sans Ethiopic typography.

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

---

## 1. Remaining Bugs & Functional Gaps (Fix First)

| Priority | Area | Current State (Observed) | Recommended Improvement |
| --- | --- | --- | --- |
| **P0** | **Onboarding start route** (`MainActivity.kt`) | `NavHost` still hardcodes `startDestination = Route.ONBOARDING` (`line 156`) even though `NegaritPreferencesRepository` persists `onboardingComplete`. | Gate initial navigation behind the first DataStore emission (lightweight loading/splash state) and send returning users directly to `Route.DASHBOARD`. |
| **P0** | **Placeholder CDN URLs & dummy hashes** (`ResumableModelDownloader.kt`) | `NegaritModelCatalog` still uses `https://models.negarit.local/...` (`hasLiveUrl = false`), empty-file SHA-256 (`e3b0c442...`) for Amharic, placeholder hash (`a7f1c3d9...`) for Gemma 3 270M, and empty hash for Gemma 3 1B-IT. | Host real HTTPS model artifacts on a CDN, pin real SHA-256 digests, flip `hasLiveUrl = true`, and add Ed25519 signature verification before production launch. |
| **P1** | **PCM audio not piped into native ASR** (`AudioAndAsr.kt`, `AsrController.kt`) | `PcmAudioRecorder` captures 16 kHz mono PCM into a bounded 5 s `PcmRingBuffer` with live RMS dB metering, but `AsrController.transcribe()` passes `pcmFlow = null` (`line 71`) and `preferences.vadSensitivityDb` is not yet used to gate silence. | Emit live `Flow<ShortArray>` frames from `PcmAudioRecorder`, apply RMS/VAD gating using `preferences.vadSensitivityDb`, and bind the live dB meter directly to the Voice Hub orb rings. |
| **P1** | **Background & Overlay services not active** (`NegaritServices.kt`) | `NegaritOverlayService` is still a shell with no `WindowManager` `TYPE_APPLICATION_OVERLAY` view (Voice Hub only shows an in-app draggable preview). `NegaritVoiceService` is referenced via `AppContainer`, and `ModelDownloadJobScheduler` exists in `ResumableModelDownloader.kt` (`line 262`), but neither is actually scheduled/started from UI flows. | Implement the system-wide floating overlay bubble with drag-to-dismiss kill zone, wire `NegaritVoiceService` start/stop (with `POST_NOTIFICATIONS` on Android 13+), and migrate 240–530 MB model downloads to **`WorkManager`** so they survive process death and app backgrounding. |
| **P1** | **Hardcoded 4-contact map** (`DeterministicPlanner.kt`) | `knownContacts` (`lines 92–101`) still contains only 4 static entries (`Abebe`, `Elsa`, `Dawit`, `Mom`). | Request optional `READ_CONTACTS` at runtime and perform fuzzy Amharic/English/phonetic matching against `ContactsContract.CommonDataKinds.Phone`, showing a disambiguation sheet when multiple matches exist. |
| **P2** | **Duplicate bottom-nav lambda** (`MainActivity.kt`) | `navigateToTab` is defined (`lines 97–107`), yet `NegaritBottomNavBar` (`lines 134–144`) repeats the identical `navController.navigate(...)` block inline. | Pass `onNavigate = navigateToTab` directly. |
| **P2** | **Untracked Room seed scope** (`NegaritDatabase.kt`) | `buildDatabase()` (`lines 119–141`) still uses `arrayOfNulls<NegaritDatabase>(1)` inside `onCreate` and launches an untracked `CoroutineScope(Dispatchers.IO)` to seed history and notes. | Inject an application-scoped coroutine dispatcher/scope (or explicit first-run initializer) so cold starts and tests are deterministic. |
| **P2** | **Template XML rules comment** (`app/src/main/res/xml/data_extraction_rules.xml`) | Still contains the default Android Studio `<!-- TODO: Use <include> and <exclude>... -->` comment despite `android:allowBackup="false"`. | Explicitly declare empty/excluded `<cloud-backup>` and `<device-transfer>` rules so local voice transcripts and notes are never extracted. |
| **P2** | **TTS shutdown lifecycle** (`NegaritApplication.kt`) | `TtsFeedbackManager.shutdown()` is only called from `Application.onTerminate()`, which Android never invokes on production devices. | Retain safe `shutdown()` for tests and manage idle resource release via `ProcessLifecycleOwner` / `DefaultLifecycleObserver` (or lazy re-init on demand). |

---

## 2. Offline AI & Amharic / Ethiopian Language Improvements

- **P0 — Real Native ASR Integration (`AsrEngine`):** Plug in an actual on-device inference runtime (e.g., **Sherpa-ONNX / Zipformer INT8** or quantized TinyASR) packaged per-ABI (`arm64-v8a` primary, `x86_64` for emulator). Right now only `SimulatedTinyAsrEngine` implements `AsrEngine`, while Live mode falls back to Android `SpeechRecognizer` (`System STT`). Verify every bundled `.so` passes **16 KB page alignment** via `.github/scripts/check_16kb_alignment.py`.
- **P0 — Real Tier 2 SLM Integration (`LiteRtPlanner` / `SlmPlanner`):** Replace `LocalRuleSlmPlanner` with **LiteRT-LM / MediaPipe LLM Inference** executing downloaded `Gemma 3 270M Compact` or `Gemma 3 1B-IT` packs with grammar-constrained JSON validated strictly against the `ActionPlan` schema before execution.
- **P1 — Ge'ez Homophone Normalization (`DeterministicPlanner.kt`):** `normalize()` currently strips `\u200B`, `።`, and `፣`, but does not fold interchangeable Ge'ez homophones common in Amharic ASR output. Add:
  - `ሐ` / `ኀ` / `ኃ` → `ሀ`, `ሠ` → `ሰ`, `ዐ` → `አ`, `ፀ` → `ጸ`
- **P1 — Ethiopic Numerals (`DeterministicPlanner.kt`):** `extractAlarmTime()` now supports `am`/`pm`/`lt` and time-of-day cues, but still only parses ASCII digits (`\d{1,2}`). Add conversion for Ethiopic numerals (`፩`–`፺`, `፲`, `፳`, etc.).
- **P1 — Multi-Language Intent Grammars (`om` & `ti`):** `SettingsScreen` and `FeatureGateCalculator` properly gate **Afaan Oromo** and **Tigrigna** when models are absent, but `DeterministicPlanner` still parses only Amharic and English. Add dedicated rule tables and test vectors for `om` and `ti` alongside their Zipformer models.
- **P2 — Model Attribution & Signature Registry:** Expose full upstream license text, model version, and Ed25519 signature verification inside Model Manager detail sheets so a compromised mirror cannot swap binaries even with valid HTTPS.
- **P2 — Deeper Native Engine Telemetry (`SettingsScreen.kt`):** Diagnostics now show live `Active STT Source`, `Tier 2 SLM Status`, `TTS Status`, and `Banking Safety Gate`. Once JNI runtimes are linked, add live RAM (`Debug.MemoryInfo`), `Build.SUPPORTED_ABIS`, real p50/p95 inference latency, and loaded model file path.

---

## 3. Security, Privacy & Play Policy Hardening

- **P0 — USSD / MMI URI Sanitization (`ActionExecutor.kt`):** `SafetyPolicy` catches USSD patterns in transcripts, but `executeDial()` (`lines 104–138`) does not validate `plan.phoneNumber` before calling `Uri.parse("tel:${plan.phoneNumber}")`. Explicitly reject `*`, `#`, `%23`, and `%2A` before firing `ACTION_DIAL` or `ACTION_CALL`.
- **P0 — Re-authenticate Before Disabling Banking Safety Gate (`SettingsScreen.kt`):** Flipping `Block Banking Apps from Voice Control` OFF still happens in a single tap. Guard disabling with an explicit warning dialog and optional `BiometricPrompt` / device credential (`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`).
- **P1 — Manifest Network Security Config (`AndroidManifest.xml`):** Add `res/xml/network_security_config.xml` enforcing `cleartextTrafficPermitted="false"` to reinforce the runtime `https://` check already present in `ResumableModelDownloader.kt`.
- **P1 — Release Minification & R8 Rules (`app/build.gradle.kts`, `app/proguard-rules.pro`):** `isMinifyEnabled = false` and `proguard-rules.pro` is still only template comments. Enable `isMinifyEnabled = true` and `isShrinkResources = true` for `release`, add keep rules for Room, OkHttp, and upcoming LiteRT-LM/JNI classes, and validate the shrunk APK in CI.
- **P1 — Optional Encrypted Local Storage:** Consider **SQLCipher** (or Android Keystore-wrapped encryption) for `negarit_offline.db` so private transcripts, contacts, and notes are protected at rest, and confirm exclusion from backups and device transfers.
- **P2 — Play Store `AccessibilityService` Disclosure:** Keep `Standard Intents (Safe)` as default. Before shipping any real `Advanced Screen Control` accessibility engine, add Google Play's mandatory prominent disclosure dialog and privacy rationale prior to opening system Accessibility settings.

---

## 4. Architecture, Code Quality & Maintainability

- **P1 — Modularize Oversized Files (Urgent — Growth Since Last Audit):** Several files crossed well past the 500-line guideline during feature expansion:
  - `NegaritViewModel.kt` (**1,367 lines**, up from 518) → split into `VoiceHubViewModel`, `ModelManagerViewModel`, `HistoryViewModel`, and `SettingsViewModel` (or focused state holders/use-cases).
  - `VoiceHubScreen.kt` (**1,275 lines**, up from 795) → extract `VoiceOrbSection.kt`, `VoiceGateBanner.kt`, `ConfirmationCard.kt`, `QuickIntentGrid.kt`, and `DraggableOverlayBubble.kt`.
  - `ModelManagerScreen.kt` (**1,110 lines**, up from 499) → extract `ModelPackCard.kt`, `StorageOverviewCard.kt`, `IntentPlaygroundCard.kt`, and `CustomUrlDialog.kt`.
  - `CommandHistoryScreen.kt` (**860 lines**) → split into `CommandHistoryList.kt` and `OfflineNotesSection.kt`.
  - `ResumableModelDownloader.kt` (**684 lines**) → extract `NegaritModelCatalog.kt` and `ModelManifestValidator.kt`.
  - `SettingsScreen.kt` (**641 lines**) → extract `TtsStatusCard.kt` and `EngineDiagnosticsCard.kt`.
  - `OnboardingScreen.kt` (**539 lines**) → extract `PermissionActionCard.kt` and `AccessibilityModeSelector.kt`.
- **P1 — Type-Safe Navigation Compose:** Replace string constants in `Route` with `@Serializable` route objects after adding `kotlinx-serialization`.
- **P2 — Package & Namespace Refactor (Post-Export):** After permanently leaving the prototype workspace, refactor `namespace = "com.example"` and `package com.example.*` to match the final app domain.
- **P2 — Extract Hardcoded UI Strings for Real Localization:** Replace inline bilingual literals with `stringResource(R.string.*)` backed by `values/strings.xml`, `values-am/`, `values-om/`, and `values-ti/`, and sync `AppCompatDelegate.setApplicationLocales(...)` with the in-app language picker.
- **P2 — Clean Unused Dependencies & Template Gradle Blocks:** Remove commented-out Firebase/CameraX/Retrofit/Moshi blocks from `app/build.gradle.kts` (and `google-services` if unused) once exported permanently.
- **P2 — Room Schema Export (`NegaritDatabase.kt`):** Change `exportSchema = false` (`line 95`) to `exportSchema = true`, commit schemas under `app/schemas/`, and write migration tests for future versions beyond `MIGRATION_1_2`.
- **P2 — Locale-Aware Timestamps (`CommandHistoryScreen.kt`):** Replace `java.text.SimpleDateFormat` (`lines 78, 853, 857`) with `java.time` (core library desugaring) or `DateUtils.getRelativeTimeSpanString`.
- **P2 — Static Analysis & Formatting:** Add **Spotless** (`ktlint`) and **Detekt** checks to `.github/workflows/pr-checks.yml`.

---

## 5. Testing Strategy (Current Progress & Remaining Gaps)

- **Already Covered (`NegaritCoreUnitTest.kt` — 12 JVM tests):** Bilingual Tier 1 intent parsing, Ge'ez normalization, `SafetyPolicy` banking/USSD/secret checks, `EthiopianTimeConverter`, `ModelManifestValidator` SHA-256 verification, `Retry-After` parsing, `PcmRingBuffer`, and all 6 `FeatureGateCalculator` gates.
- **Still Starter Placeholders:** `ExampleUnitTest.kt` (`2 + 2 == 4`) and `ExampleRobolectricTest.kt` (`app_name` non-blank).

| Priority | Test Suite | What to Cover |
| --- | --- | --- |
| **P1** | **`ResumableModelDownloaderTest` (MockWebServer)** | HTTP `206 Partial Content` resume offset, `200 OK` full restart, `Pause` preserving `.part`, `Cancel` aborting OkHttp call + deleting `.part` + returning `Idle`, Wi-Fi-only guard, HTTPS rejection, SHA-256 mismatch failure, and atomic `.part` → `.bin` rename. |
| **P1** | **`NegaritDatabaseTest` (Robolectric)** | `MIGRATION_1_2`, `VoiceCommandDao` & `LocalNoteDao` full CRUD, search/filter flows, and `clearAll()`. |
| **P1** | **`NegaritViewModelTest` (Coroutines Test)** | `FeatureGateState` transitions across permission changes, 5 s safety confirmation timeout auto-abort, `SYSTEM_STT` vs `SIMULATED` routing, Tier 2 SLM locked fallback, and `cancelModelDownload` state cleanup. |
| **P1** | **`DeterministicPlannerTest` expansion** | Add 40+ edge cases covering Ge'ez homophones, Ethiopic numerals, mixed Amharic/English code-switching, `om`/`ti` grammars (when added), malformed colons, and empty/noisy transcripts. |
| **P2** | **Compose UI Tests (Robolectric)** | Verify Voice Hub mic gate banners (`btn_gate_grant_mic`, `btn_gate_go_models`), `btn_grant_overlay`, Model Manager `Cancel`/`Pause`/`Resume`/`Test` buttons, `badge_tier2_slm_gate`, Settings `btn_open_tts_settings`, and History `Notes` CRUD via existing `testTag`s. |
| **P2** | **Visual / Screenshot Regression** | Add **Paparazzi** or **Roborazzi** snapshots for dark theme, `fontScale = 1.5f`, and Ge'ez glyph metrics to prevent clipping. |

---

## 6. Accessibility, Motion & Responsive UI

- **P1 — TalkBack Live Regions:** Add `Modifier.semantics { liveRegion = LiveRegionMode.Polite / Assertive }` to the live transcript card, mic gate banner, and 5-second safety confirmation countdown card.
- **P1 — Font Scale (`1.3x`–`2.0x`) & Ge'ez Line Height Audit:** Audit all `FlowRow` buttons, `StatusPill` badges, bottom nav labels, and `ModelPackCard` rows at `fontScale = 1.5f` so taller Ethiopic glyphs never clip.
- **P2 — Adaptive `WindowSizeClass` Layouts:** Replace the fixed `widthIn(max = 520.dp)` portrait shell on `Medium`/`Expanded` devices (tablets/foldables) with a `NavigationRail`, List-Detail split on `CommandHistoryScreen`, and side-by-side Voice Orb + Quick Intents on `VoiceHubScreen`.
- **P2 — Haptic Feedback:** Add tactile cues (`HapticFeedbackType.LongPress` / `TextHandleMove`) on orb start/stop, confirmation appearance, and banking safety blocks.
- **P2 — High-Contrast Outdoor Legibility:** Verify WCAG `>= 4.5:1` contrast across `onSurfaceVariant`, `secondary`, and `tertiary` badge pairings for bright outdoor daylight readability.

---

## 7. CI/CD & Release Pipeline Polish

- **P0/P1 — Align CI Workflow Secret Names (`ci-checks.yml`, `release.yml`):** A direct scan of the current workflow files shows `ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PASSWORD` being validated and passed to Gradle, while **`ANDROID_KEY_ALIAS`** and **`ANDROID_KEY_PASSWORD`** are **not** referenced in `ci-checks.yml` or `release.yml` (causing `build.gradle.kts` to fall back to default alias `"upload"` and null key password unless aligned). Verify and explicitly validate/pass all 4 secrets end-to-end across both workflows.
- **P1 — Real Signature Verification Before Publishing (`release.yml`):** Run `apksigner verify --print-certs` on the signed release APK and `jarsigner -verify` on the AAB before creating the GitHub Release, failing fast on unsigned or mis-signed outputs.
- **P1 — Extract Composite Action (`.github/actions/setup-android-env/action.yml`):** Deduplicate the JDK 21 + preinstalled Android SDK + Gradle setup block currently repeated across workflows.
- **P1 — Upload R8 Mapping Files:** Once `isMinifyEnabled = true` is enabled, attach `app/build/outputs/mapping/release/mapping.txt` to releases or CI artifacts.
- **P1 — Pin Actions & Add Dependabot:** Pin GitHub Actions to commit SHAs (rather than `@v4`/`@v5`) and add `.github/dependabot.yml` for `github-actions` and `gradle`.
- **P2 — Grouped Changelog & Repo Governance Files:** Group `release.yml` notes by Features/Fixes/Security/Maintenance, attach `16kb-audit-report.txt`, and add root `LICENSE` and `SECURITY.md` files (with responsible disclosure guidance for banking safety bypasses).

---

## Suggested Implementation Order

1. **Wave 1 (Quick Blockers & Hardening):** Fix `MainActivity.kt` returning-user `startDestination` and duplicate `navigateToTab` lambda; add `tel:` URI USSD/MMI sanitization in `ActionExecutor.kt`; add `res/xml/network_security_config.xml` and clean `data_extraction_rules.xml`; align all 4 signing secrets + add `apksigner`/`jarsigner` verification in CI workflows.
2. **Wave 2 (Modularity & Test Depth):** Split `NegaritViewModel.kt`, `VoiceHubScreen.kt`, `ModelManagerScreen.kt`, `CommandHistoryScreen.kt`, `ResumableModelDownloader.kt`, and `SettingsScreen.kt` under ~500 lines each; add `MockWebServer` downloader tests, Room `MIGRATION_1_2` Robolectric tests, and `NegaritViewModelTest`.
3. **Wave 3 (Real Models, Live Audio & Contacts):** Host real HTTPS model artifacts + pinned SHA-256/Ed25519 hashes; pipe live `PcmAudioRecorder` frames + `vadSensitivityDb` gating into native `AsrEngine` (Sherpa-ONNX / TinyASR); bind `LiteRtPlanner` (Gemma 3 270M / 1B-IT); add `READ_CONTACTS` fuzzy lookup, Ge'ez homophone folding, Ethiopic numerals, and `WorkManager` background downloads.
4. **Wave 4 (Scale, Security Polish & Play Readiness):** Enable R8 minification + mapping upload, add biometric re-auth for disabling banking safety, build real `NegaritOverlayService` `WindowManager` bubble + `NegaritVoiceService` UI toggle, extract localized `strings.xml` (`am`/`en`/`om`/`ti`), add `WindowSizeClass` tablet layouts, TalkBack live regions, and screenshot regression tests.
